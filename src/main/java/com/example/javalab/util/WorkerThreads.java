package com.example.javalab.util;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * 풀의 스레드를 만들고, 내릴 때 완전히 끝날 때까지 기다린다.
 * awaitTermination은 스레드가 사라지기 직전에 돌아올 수 있어, 그 틈에 WAS가 남은 스레드로 보고 경고한다.
 */
public final class WorkerThreads implements ThreadFactory {

    private static final long WAIT_MILLIS = 3000;

    private final String name;
    private final Set<Thread> threads = ConcurrentHashMap.newKeySet();

    public WorkerThreads(String name) {
        this.name = name;
    }

    @Override
    public Thread newThread(Runnable task) {
        threads.removeIf(thread -> thread.getState() == Thread.State.TERMINATED);
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        threads.add(thread);
        return thread;
    }

    public void stop(ExecutorService executor) {
        executor.shutdownNow();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MILLIS);
        try {
            for (Thread thread : threads) {
                // join(0)은 끝없이 기다리므로 최소 1ms를 준다
                thread.join(Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
