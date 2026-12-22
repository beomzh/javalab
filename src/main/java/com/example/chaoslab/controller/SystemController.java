package com.example.chaoslab.controller;

import com.example.chaoslab.env.RuntimeEnvironment;
import org.slf4j.MDC;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/system")
public class SystemController {

    private final RuntimeEnvironment environment;

    public SystemController(RuntimeEnvironment environment) {
        this.environment = environment;
    }

    @GetMapping("/info")
    public Map<String, Object> info() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", environment.snapshot());
        body.put("requestId", MDC.get("requestId"));
        return body;
    }
}
