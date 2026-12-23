package com.example.chaoslab.controller;

import com.example.chaoslab.service.StorageScenarios;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

@RestController
@RequestMapping("/api/io")
public class IoController {

    private final StorageScenarios storage;

    public IoController(StorageScenarios storage) {
        this.storage = storage;
    }

    @PostMapping("/log/flood")
    public Map<String, Object> flood(
            @RequestParam("lines") int lines,
            @RequestParam(name = "ratePerSecond", defaultValue = "1000") int ratePerSecond,
            @RequestParam(name = "stackDepth", defaultValue = "0") int stackDepth,
            @RequestParam(name = "level", defaultValue = "INFO") StorageScenarios.Level level,
            @RequestParam(name = "output", defaultValue = "FILE") StorageScenarios.Output output) {
        return ApiResponse.ok(storage.flood(lines, ratePerSecond, stackDepth, level, output).snapshot());
    }

    @PostMapping("/disk/fill")
    public Map<String, Object> fill(@RequestParam("sizeMb") int sizeMb,
                                    @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(storage.fill(sizeMb, minutes).snapshot());
    }

    @GetMapping("/disk/files")
    public Map<String, Object> files() throws IOException {
        return ApiResponse.ok(storage.files());
    }

    @DeleteMapping("/disk/files")
    public Map<String, Object> deleteFiles() throws IOException {
        return ApiResponse.ok(Collections.singletonMap("deleted", storage.deleteFiles()));
    }
}
