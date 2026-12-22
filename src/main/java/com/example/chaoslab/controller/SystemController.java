package com.example.chaoslab.controller;

import com.example.chaoslab.env.RuntimeEnvironment;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.ChaosGate;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.ControlServer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final RuntimeEnvironment environment;
    private final ChaosGate gate;
    private final Limits limits;
    private final ControlServer control;
    private final List<Scenario> scenarios;

    public SystemController(RuntimeEnvironment environment, ChaosGate gate, Limits limits,
                            ControlServer control, List<Scenario> scenarios) {
        this.environment = environment;
        this.gate = gate;
        this.limits = limits;
        this.control = control;
        this.scenarios = scenarios;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> data = environment.snapshot();
        data.put("chaos", gate.snapshot());
        data.put("control", control.snapshot());
        data.put("guardrails", limits.snapshot());
        return ApiResponse.ok(data);
    }

    /** 시나리오별로 지금 실행할 수 있는지와 막힌 이유. */
    @GetMapping("/preflight")
    public Map<String, Object> preflight() {
        List<Object> result = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            ChaosException denial = gate.denial(scenario);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", scenario.getId());
            item.put("title", scenario.getTitle());
            item.put("risk", scenario.getRisk());
            item.put("scope", scenario.getScope());
            item.put("status", denial == null ? "READY" : "BLOCKED");
            item.put("reason", denial == null ? null : denial.getMessage());
            result.add(item);
        }
        return ApiResponse.ok(result);
    }
}
