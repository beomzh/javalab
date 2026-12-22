package com.example.chaoslab.controller;

import com.example.chaoslab.service.CpuSpikeScenario;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/cpu")
public class CpuController {

    private final CpuSpikeScenario spike;

    public CpuController(CpuSpikeScenario spike) {
        this.spike = spike;
    }

    @PostMapping("/spike")
    public Map<String, Object> spike(@RequestParam("threads") int threads, @RequestParam("seconds") int seconds) {
        return ApiResponse.ok(spike.start(threads, seconds).snapshot());
    }
}
