package com.example.chaoslab.job;

import com.example.chaoslab.guard.ChaosException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** 모든 장애를 Job으로 실행한다. 중지를 잊어도 만료 시간이 지나면 멈춘다. */
@Component
public class JobRegistry implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(JobRegistry.class);
    private static final int KEEP_FINISHED = 50;
    private static final long STOP_WAIT_MILLIS = 3000;

    private final Map<String, Job> jobs = new LinkedHashMap<>();
    private final ScheduledThreadPoolExecutor timer;
    private boolean closed;

    public JobRegistry() {
        timer = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "chaos-timer");
            thread.setDaemon(true);
            return thread;
        });
        timer.setRemoveOnCancelPolicy(true);
    }

    public static String newId(String scenario) {
        return scenario + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** 같은 시나리오를 겹쳐 실행하면 상한이 의미가 없어지므로 하나만 허용한다. */
    public synchronized void requireIdle(String scenario) {
        for (Job job : jobs.values()) {
            if (job.getScenario().equals(scenario) && job.getState() == Job.State.RUNNING) {
                throw new ChaosException(409, "ALREADY_RUNNING", "이미 실행 중입니다: " + job.getId());
            }
        }
    }

    public synchronized Job start(String id, String scenario, String title, Map<String, Object> params,
                                  long ttlSeconds, Job.Body body, Consumer<Job> onEnd) {
        if (closed) {
            throw new ChaosException(503, "SHUTTING_DOWN", "앱이 종료되는 중입니다");
        }
        requireIdle(scenario);
        Job job = new Job(id, scenario, title, params, ttlSeconds);
        ScheduledFuture<?> expiry = timer.schedule(
                () -> job.requestStop(Job.State.EXPIRED), ttlSeconds, TimeUnit.SECONDS);
        try {
            job.start(body, () -> {
                expiry.cancel(false);
                onEnd.accept(job);
            });
        } catch (Throwable e) {
            expiry.cancel(false);
            throw e;
        }
        jobs.put(id, job);
        trim();
        return job;
    }

    private void trim() {
        int excess = jobs.size() - KEEP_FINISHED;
        for (Iterator<Job> it = jobs.values().iterator(); excess > 0 && it.hasNext(); ) {
            if (it.next().getState() != Job.State.RUNNING) {
                it.remove();
                excess--;
            }
        }
    }

    /** 최근 것이 앞에 온다. */
    public synchronized List<Job> list() {
        List<Job> result = new ArrayList<>(jobs.values());
        Collections.reverse(result);
        return result;
    }

    public synchronized List<Job> running() {
        List<Job> result = new ArrayList<>();
        for (Job job : jobs.values()) {
            if (job.getState() == Job.State.RUNNING) {
                result.add(job);
            }
        }
        return result;
    }

    public synchronized Job get(String id) {
        Job job = jobs.get(id);
        if (job == null) {
            throw new ChaosException(404, "JOB_NOT_FOUND", "없는 Job입니다: " + id);
        }
        return job;
    }

    /** 모두에게 먼저 중지를 알린 뒤 기다린다. 제한 시간 안에 끝나지 않은 Job을 돌려준다. */
    public List<Job> stop(List<Job> targets) {
        for (Job job : targets) {
            job.requestStop(Job.State.STOPPED);
        }
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STOP_WAIT_MILLIS);
        List<Job> remaining = new ArrayList<>();
        for (Job job : targets) {
            try {
                if (!job.await(Math.max(0, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())))) {
                    remaining.add(job);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                remaining.add(job);
            }
        }
        if (!remaining.isEmpty()) {
            log.warn("중지 요청 후에도 끝나지 않은 Job: {}", remaining.size());
        }
        return remaining;
    }

    public void every(long seconds, Runnable task) {
        timer.scheduleWithFixedDelay(() -> {
            try {
                task.run();
            } catch (Throwable e) {
                // OOM을 일으키는 앱이라 Error도 잡는다. 예외가 새면 이후 실행이 모두 취소된다
                log.error("주기 작업이 실패했습니다", e);
            }
        }, seconds, seconds, TimeUnit.SECONDS);
    }

    @Override
    public void destroy() {
        synchronized (this) {
            closed = true;
        }
        stop(running());
        timer.shutdownNow();
    }
}
