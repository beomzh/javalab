package com.example.chaoslab.controller;

import com.example.chaoslab.conn.ConnectionService;
import com.example.chaoslab.conn.Target;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/conn")
public class ConnectionController {

    private final ConnectionService connections;

    public ConnectionController(ConnectionService connections) {
        this.connections = connections;
    }

    @GetMapping("/targets")
    public Map<String, Object> list() {
        return ApiResponse.ok(connections.list());
    }

    @PostMapping("/targets")
    public Map<String, Object> add(@RequestBody Target target) {
        return ApiResponse.ok(connections.add(target));
    }

    @DeleteMapping("/targets/{id}")
    public Map<String, Object> remove(@PathVariable("id") String id) {
        connections.remove(id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/targets/{id}/test")
    public Map<String, Object> test(@PathVariable("id") String id,
                                    @RequestParam(name = "count", defaultValue = "1") int count,
                                    @RequestParam(name = "intervalMs", defaultValue = "0") int intervalMs) {
        return ApiResponse.ok(connections.test(id, count, intervalMs));
    }

    @PostMapping("/test-all")
    public Map<String, Object> testAll() {
        return ApiResponse.ok(connections.testAll());
    }

    @PostMapping("/monitor")
    public Map<String, Object> monitor(@RequestParam(name = "intervalSeconds", defaultValue = "10") int intervalSeconds,
                                       @RequestParam(name = "minutes", defaultValue = "10") int minutes) {
        return ApiResponse.ok(connections.monitor(intervalSeconds, minutes).snapshot());
    }
}
