package com.example.chaoslab.controller;

import com.example.chaoslab.guard.SelfAddress;
import com.example.chaoslab.service.ThreadDump;
import com.example.chaoslab.service.ThreadScenarios;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/thread")
public class ThreadController {

    private final ThreadScenarios threads;

    public ThreadController(ThreadScenarios threads) {
        this.threads = threads;
    }

    @PostMapping("/starve")
    public Map<String, Object> starve(@RequestAttribute(SelfAddress.ATTRIBUTE) SelfAddress self,
                                      @RequestParam("count") int count, @RequestParam("seconds") int seconds) {
        return ApiResponse.ok(threads.starve(self, count, seconds).snapshot());
    }

    @GetMapping("/hold")
    public Map<String, Object> hold(@RequestParam("key") String key) throws InterruptedException {
        threads.hold(key);
        return ApiResponse.ok(null);
    }

    @PostMapping("/create")
    public Map<String, Object> create(@RequestParam("count") int count,
                                      @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(threads.create(count, minutes).snapshot());
    }

    @PostMapping("/deadlock")
    public Map<String, Object> deadlock(
            @RequestParam(name = "type", defaultValue = "REENTRANT") ThreadScenarios.DeadlockType type,
            @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(threads.deadlock(type, minutes).snapshot());
    }

    @GetMapping("/dump")
    public Map<String, Object> dump() {
        return ApiResponse.ok(ThreadDump.take());
    }
}
