package com.example.chaoslab.service;

import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 지정한 스레드 수만큼 코어를 쉬지 않고 쓴다. */
@Service
public class CpuSpikeScenario {

    /** 스스로 끝나지 못했을 때를 위한 여유. */
    private static final int EXPIRY_MARGIN_SECONDS = 10;

    /** JIT가 계산을 없애지 못하게 결과를 남긴다. */
    @SuppressWarnings("unused")
    private static volatile double sink;

    private final Limits limits;
    private final ScenarioRunner runner;

    public CpuSpikeScenario(Limits limits, ScenarioRunner runner) {
        this.limits = limits;
        this.runner = runner;
    }

    public Job start(int threads, int seconds) {
        Limits.require("threads", threads, limits.get(Limits.Key.CPU_THREADS));
        Limits.require("seconds", seconds, limits.get(Limits.Key.CPU_SECONDS));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("threads", threads);
        params.put("seconds", seconds);
        return runner.start(Scenario.CPU_SPIKE, params, seconds + EXPIRY_MARGIN_SECONDS, job -> burn(job, threads, seconds));
    }

    private static void burn(Job job, int threads, int seconds) throws InterruptedException {
        AtomicBoolean running = new AtomicBoolean(true);
        List<Thread> workers = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                Thread worker = new Thread(() -> spin(running), "chaos-" + job.getId() + "-" + i);
                worker.setDaemon(true);
                worker.start();
                workers.add(worker);
            }
            TimeUnit.SECONDS.sleep(seconds);
        } finally {
            running.set(false);
            for (Thread worker : workers) {
                worker.join(1000);
            }
        }
    }

    private static void spin(AtomicBoolean running) {
        double value = 1;
        while (running.get()) {
            for (int i = 1; i <= 10_000; i++) {
                value = Math.sqrt(value + i) * Math.sin(i);
                value = Math.abs(value);
            }
            sink = value;
        }
    }
}
