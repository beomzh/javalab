package com.example.chaoslab.controller;

import com.example.chaoslab.service.MemoryScenarios;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/jvm")
public class JvmController {

    private final MemoryScenarios memory;

    public JvmController(MemoryScenarios memory) {
        this.memory = memory;
    }

    @PostMapping("/heap/leak")
    public Map<String, Object> leak(@RequestParam("maxMb") int maxMb,
                                    @RequestParam(name = "chunkKb", defaultValue = "1024") int chunkKb,
                                    @RequestParam(name = "intervalMs", defaultValue = "100") int intervalMs,
                                    @RequestParam(name = "shape", defaultValue = "BYTES") MemoryScenarios.Shape shape,
                                    @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(memory.heap(shape, chunkKb, intervalMs, maxMb, minutes).snapshot());
    }

    @PostMapping("/heap/exhaust")
    public Map<String, Object> exhaust(@RequestParam("maxMb") int maxMb,
                                       @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(memory.heap(MemoryScenarios.Shape.BYTES, 1024, 0, maxMb, minutes).snapshot());
    }

    @PostMapping("/heap/clear")
    public Map<String, Object> clear() {
        return ApiResponse.ok(memory.clear());
    }

    @PostMapping("/metaspace")
    public Map<String, Object> metaspace(@RequestParam("maxClasses") int maxClasses,
                                         @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(memory.metaspace(maxClasses, minutes).snapshot());
    }

    @PostMapping("/direct")
    public Map<String, Object> direct(@RequestParam("maxMb") int maxMb,
                                      @RequestParam(name = "chunkMb", defaultValue = "8") int chunkMb,
                                      @RequestParam(name = "minutes", defaultValue = "5") int minutes) {
        return ApiResponse.ok(memory.direct(chunkMb, maxMb, minutes).snapshot());
    }

    @PostMapping("/stackoverflow")
    public Map<String, Object> stackOverflow(@RequestParam(name = "depth", defaultValue = "0") int depth) {
        return ApiResponse.ok(memory.stackOverflow(depth).snapshot());
    }

    @PostMapping("/gc")
    public Map<String, Object> gc() {
        return ApiResponse.ok(memory.gc());
    }
}
