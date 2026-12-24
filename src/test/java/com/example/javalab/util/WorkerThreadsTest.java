package com.example.javalab.util;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

class WorkerThreadsTest {

    /** 멈춘 직후에 살아 있으면 Tomcat이 메모리 누수로 경고한다. 드문 틈이라 여러 번 본다. */
    @Test
    void noThreadIsAliveAfterStop() throws Exception {
        for (int i = 0; i < 2000; i++) {
            WorkerThreads workers = new WorkerThreads("test-worker");
            ExecutorService pool = Executors.newSingleThreadExecutor(workers);
            Thread thread = pool.submit(Thread::currentThread).get();
            workers.stop(pool);
            assertThat(thread.isAlive()).isFalse();
        }
    }
}
