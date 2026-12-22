package com.example.chaoslab.job;

import com.example.chaoslab.guard.ChaosException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JobRegistryTest {

    private final JobRegistry jobs = new JobRegistry();

    @AfterEach
    void close() {
        jobs.destroy();
    }

    @Test
    void stopsAndExpires() throws Exception {
        Job stopped = start("a", 60, job -> Thread.sleep(60_000));
        assertThat(jobs.stop(jobs.running())).isEmpty();
        assertThat(stopped.getState()).isEqualTo(Job.State.STOPPED);

        Job expired = start("b", 1, job -> Thread.sleep(60_000));
        assertThat(expired.await(5000)).isTrue();
        assertThat(expired.getState()).isEqualTo(Job.State.EXPIRED);
    }

    @Test
    void recordsErrorsAsFailure() throws Exception {
        Job job = start("a", 60, j -> {
            throw new OutOfMemoryError("test");
        });
        assertThat(job.await(5000)).isTrue();
        assertThat(job.getState()).isEqualTo(Job.State.FAILED);
        assertThat(job.snapshot().get("error").toString()).contains("OutOfMemoryError");
    }

    @Test
    void refusesSameScenarioTwice() {
        start("a", 60, job -> Thread.sleep(60_000));
        assertThatThrownBy(() -> start("a", 60, job -> { })).isInstanceOf(ChaosException.class);
    }

    @Test
    void reportsJobsThatIgnoreStop() {
        CountDownLatch release = new CountDownLatch(1);
        start("stuck", 60, job -> {
            while (release.getCount() > 0) {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    // 중지를 무시하는 작업을 흉내 낸다
                }
            }
        });
        List<Job> remaining = jobs.stop(jobs.running());
        release.countDown();
        assertThat(remaining).hasSize(1);
    }

    private Job start(String scenario, long ttl, Job.Body body) {
        return jobs.start(JobRegistry.newId(scenario), scenario, scenario, Collections.emptyMap(), ttl, body, j -> { });
    }

    /** 스레드가 남은 채로 중지됐다고 하면 war를 내릴 때 누수로 이어진다. */
    @Test
    void threadIsGoneWhenStopReturns() {
        JobRegistry registry = new JobRegistry();
        int alive = 0;
        for (int i = 0; i < 300; i++) {
            Thread[] used = new Thread[1];
            CountDownLatch started = new CountDownLatch(1);
            registry.start("gone-" + i, "gone", "t", Collections.emptyMap(), 60, job -> {
                used[0] = Thread.currentThread();
                started.countDown();
                Thread.sleep(60_000);
            }, job -> { });
            try {
                started.await();
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            assertThat(registry.stop(registry.running())).isEmpty();
            alive += used[0].isAlive() ? 1 : 0;
        }
        registry.destroy();
        assertThat(alive).isZero();
    }
}
