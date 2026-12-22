package com.example.chaoslab.controller;

import com.example.chaoslab.guard.AuditLog;
import com.example.chaoslab.guard.ChaosGate;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.JobRegistry;
import com.example.chaoslab.job.ScenarioRunner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 실행 중인 장애의 조회와 중지, 잠금, 이력. */
@RestController
@RequestMapping("/api")
public class JobController {

    private final JobRegistry jobs;
    private final ScenarioRunner runner;
    private final ChaosGate gate;
    private final AuditLog audit;

    public JobController(JobRegistry jobs, ScenarioRunner runner, ChaosGate gate, AuditLog audit) {
        this.jobs = jobs;
        this.runner = runner;
        this.gate = gate;
        this.audit = audit;
    }

    @GetMapping("/jobs")
    public Map<String, Object> list() {
        List<Object> result = new ArrayList<>();
        for (Job job : jobs.list()) {
            result.add(job.snapshot());
        }
        return ApiResponse.ok(result);
    }

    @PostMapping("/jobs/{id}/stop")
    public Map<String, Object> stop(@PathVariable("id") String id) {
        return ApiResponse.ok(runner.stop(id).snapshot());
    }

    @PostMapping("/reset")
    public Map<String, Object> reset() {
        return ApiResponse.ok(runner.stopAll("서비스 포트"));
    }

    @PostMapping("/chaos/unlock")
    public Map<String, Object> unlock() {
        runner.unlock();
        return ApiResponse.ok(gate.snapshot());
    }

    @PostMapping("/chaos/lock")
    public Map<String, Object> lock() {
        return ApiResponse.ok(runner.lock());
    }

    @GetMapping("/audit")
    public Map<String, Object> audit() {
        return ApiResponse.ok(audit.recent());
    }
}
