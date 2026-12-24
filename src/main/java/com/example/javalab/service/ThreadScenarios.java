package com.example.javalab.service;

import com.example.javalab.guard.ChaosException;
import com.example.javalab.guard.Limits;
import com.example.javalab.guard.Scenario;
import com.example.javalab.guard.SelfAddress;
import com.example.javalab.job.ControlServer;
import com.example.javalab.job.Job;
import com.example.javalab.job.ScenarioRunner;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/** 스레드 고갈, 데드락, 대량 생성. */
@Service
public class ThreadScenarios {

    public enum DeadlockType { REENTRANT, SYNCHRONIZED }

    /** 자기 자신에게 보낸 요청이 기다리는 곳. */
    private static final class Hold {
        final String key = UUID.randomUUID().toString();
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger waiting = new AtomicInteger();
        final long seconds;

        Hold(long seconds) {
            this.seconds = seconds;
        }
    }

    private static final int DRAIN_SECONDS = 2;

    private final ScenarioRunner runner;
    private final Limits limits;
    private final ControlServer control;
    private volatile Hold hold;

    public ThreadScenarios(ScenarioRunner runner, Limits limits, ControlServer control) {
        this.runner = runner;
        this.limits = limits;
        this.control = control;
    }

    /** 자기 자신에게 요청을 보내 WAS 스레드를 실제로 차지한다. controlPort를 주면 그 포트로 제어 화면을 먼저 연다. */
    public Job starve(SelfAddress self, int count, int seconds, Integer controlPort) {
        Limits.require("count", count, limits.get(Limits.Key.STARVE_REQUESTS));
        Limits.require("seconds", seconds, limits.get(Limits.Key.DELAY_SECONDS));
        if (controlPort != null) {
            // macOS에서는 WAS와 같은 포트도 열려서 서비스 요청을 가로챈다
            if (controlPort == self.getPort()) {
                throw new ChaosException(400, "BAD_REQUEST", "제어 포트는 WAS가 쓰는 포트와 달라야 합니다: " + controlPort);
            }
            control.open(controlPort);
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("count", count);
        params.put("seconds", seconds);
        params.put("controlPort", control.port() > 0 ? control.port() : null);
        return runner.start(Scenario.THREAD_STARVE, params, seconds + 10, job -> occupy(job, self, count, seconds));
    }

    private void occupy(Job job, SelfAddress self, int count, int seconds) throws Exception {
        Hold current = new Hold(seconds + 10L);
        hold = current;
        String request = "GET " + self.getContextPath() + "/api/thread/hold?key=" + current.key + " HTTP/1.1\r\n"
                + "Host: localhost\r\nConnection: close\r\n\r\n";
        List<Socket> sockets = new ArrayList<>();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        try {
            for (int i = 0; i < count && !job.isStopRequested(); i++) {
                Socket socket = new Socket();
                sockets.add(socket);
                socket.connect(new InetSocketAddress(InetAddress.getByName(self.getHost()), self.getPort()), 3000);
                socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            }
            while (System.nanoTime() < end && !job.isStopRequested()) {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("sent", sockets.size());
                result.put("occupied", current.waiting.get());
                job.setResult(result);
                Thread.sleep(500);
            }
        } finally {
            hold = null;
            current.release.countDown();
            // 응답이 끝나기 전에 앱이 내려가면 WAS가 처리 중인 요청이 남았다고 보므로 잠깐 기다린다
            long drained = System.nanoTime() + TimeUnit.SECONDS.toNanos(DRAIN_SECONDS);
            for (Socket socket : sockets) {
                try {
                    drain(socket, drained);
                    socket.close();
                } catch (IOException e) {
                    // 이미 끊긴 연결이다
                }
            }
        }
    }

    /** 서버가 응답을 마치고 연결을 닫을 때까지 읽는다. */
    private static void drain(Socket socket, long deadline) throws IOException {
        byte[] buffer = new byte[1024];
        long left;
        try {
            while ((left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())) > 0) {
                socket.setSoTimeout((int) left);
                if (socket.getInputStream().read(buffer) < 0) {
                    return;
                }
            }
        } catch (SocketException | SocketTimeoutException e) {
            // 연결되지 않았거나 응답이 늦다. 더 기다리지 않는다
        }
    }

    /** starve가 보낸 요청만 여기서 기다린다. */
    public void hold(String key) throws InterruptedException {
        Hold current = hold;
        if (current == null || !current.key.equals(key)) {
            throw new ChaosException(404, "NOT_FOUND", "WAS 스레드 고갈 테스트가 쓰는 내부 경로입니다");
        }
        current.waiting.incrementAndGet();
        try {
            current.release.await(current.seconds, TimeUnit.SECONDS);
        } finally {
            current.waiting.decrementAndGet();
        }
    }

    public Job create(int count, int minutes) {
        Limits.require("count", count, limits.get(Limits.Key.THREADS));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("count", count);
        return runner.start(Scenario.THREAD_CREATE, params, ttl(minutes), job -> {
            CountDownLatch release = new CountDownLatch(1);
            List<Thread> threads = new ArrayList<>(count);
            try {
                Map<String, Object> result = new LinkedHashMap<>();
                try {
                    while (threads.size() < count && !job.isStopRequested()) {
                        Thread thread = daemon(job, threads.size(), () -> await(release));
                        thread.start();
                        threads.add(thread);
                    }
                    result.put("outcome", "LIMIT_REACHED");
                } catch (OutOfMemoryError e) {
                    // 만들 수 있는 스레드를 다 썼다. 더는 만들지 못하는 상태를 유지한다
                    result.put("outcome", "OUT_OF_MEMORY");
                    result.put("message", String.valueOf(e.getMessage()));
                }
                result.put("threads", threads.size());
                job.setResult(result);
                job.hold();
            } finally {
                release.countDown();
                for (Thread thread : threads) {
                    thread.join(1000);
                }
            }
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public Job deadlock(DeadlockType type, int minutes) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", type);
        return type == DeadlockType.REENTRANT
                ? runner.start(Scenario.DEADLOCK, params, ttl(minutes), ThreadScenarios::reentrant)
                : runner.start(Scenario.DEADLOCK_SYNCHRONIZED, params, ttl(minutes), ThreadScenarios::synchronize);
    }

    private static void reentrant(Job job) throws InterruptedException {
        ReentrantLock a = new ReentrantLock();
        ReentrantLock b = new ReentrantLock();
        CyclicBarrier both = new CyclicBarrier(2);
        Thread first = daemon(job, 1, () -> lockBoth(a, b, both));
        Thread second = daemon(job, 2, () -> lockBoth(b, a, both));
        try {
            first.start();
            second.start();
            job.hold();
        } finally {
            first.interrupt();
            second.interrupt();
            first.join(1000);
            second.join(1000);
        }
    }

    private static void lockBoth(ReentrantLock mine, ReentrantLock other, CyclicBarrier both) {
        try {
            mine.lockInterruptibly();
            try {
                both.await();
                other.lockInterruptibly();
                other.unlock();
            } finally {
                mine.unlock();
            }
        } catch (Exception e) {
            // 중지되면 인터럽트로 빠져나온다
        }
    }

    /** synchronized는 인터럽트로 풀 수 없다. 멈춘 척하지 않도록 스레드가 살아 있는 동안 Job도 끝내지 않는다. */
    private static void synchronize(Job job) {
        Object a = new Object();
        Object b = new Object();
        CyclicBarrier both = new CyclicBarrier(2);
        Thread first = daemon(job, 1, () -> monitorBoth(a, b, both));
        Thread second = daemon(job, 2, () -> monitorBoth(b, a, both));
        first.start();
        second.start();
        while (first.isAlive() || second.isAlive()) {
            try {
                first.join();
                second.join();
            } catch (InterruptedException e) {
                // 중지 요청이 와도 풀 방법이 없다
            }
        }
    }

    private static void monitorBoth(Object mine, Object other, CyclicBarrier both) {
        synchronized (mine) {
            try {
                both.await();
            } catch (Exception e) {
                return;
            }
            synchronized (other) {
                other.notifyAll();
            }
        }
    }

    private static Thread daemon(Job job, int number, Runnable task) {
        Thread thread = new Thread(task, "chaos-" + job.getId() + "-" + number);
        thread.setDaemon(true);
        return thread;
    }

    private long ttl(int minutes) {
        return Limits.require("minutes", minutes, limits.get(Limits.Key.JOB_MINUTES)) * 60L;
    }
}
