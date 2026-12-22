package com.example.chaoslab.env;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/** 컨테이너 여부와 cgroup 자원 제한. 제한이 없거나 읽을 수 없으면 null이다. */
final class ContainerLimits {

    /** cgroup v1은 무제한을 아주 큰 수로 표시한다. */
    private static final long UNLIMITED = 1L << 60;

    private final Path root;

    ContainerLimits() {
        this(Paths.get("/"));
    }

    ContainerLimits(Path root) {
        this.root = root;
    }

    Map<String, Object> read(boolean kubernetes) {
        Map<String, Object> result = new LinkedHashMap<>();
        boolean v2 = Files.exists(root.resolve("sys/fs/cgroup/cgroup.controllers"));
        boolean v1 = !v2 && Files.exists(root.resolve("sys/fs/cgroup/memory"));
        result.put("container", kubernetes
                || Files.exists(root.resolve(".dockerenv"))
                || Files.exists(root.resolve("run/.containerenv")));
        result.put("kubernetes", kubernetes);
        result.put("cgroupVersion", v2 ? Integer.valueOf(2) : v1 ? Integer.valueOf(1) : null);
        result.put("memoryLimitBytes", limit(v2 ? "memory.max" : "memory/memory.limit_in_bytes"));
        result.put("cpuLimit", v2 ? cpuV2() : cpuV1());
        result.put("pidsLimit", limit(v2 ? "pids.max" : "pids/pids.max"));
        return result;
    }

    private Double cpuV2() {
        String value = file("cpu.max");
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\s+");
        return parts.length == 2 ? ratio(number(parts[0]), number(parts[1])) : null;
    }

    private Double cpuV1() {
        return ratio(limit("cpu/cpu.cfs_quota_us"), limit("cpu/cpu.cfs_period_us"));
    }

    private static Double ratio(Long quota, Long period) {
        return quota == null || period == null ? null : (double) quota / period;
    }

    private Long limit(String name) {
        return number(file(name));
    }

    private static Long number(String value) {
        if (value == null || !value.matches("\\d{1,19}")) {
            return null;
        }
        try {
            long parsed = Long.parseLong(value);
            return parsed <= 0 || parsed >= UNLIMITED ? null : parsed;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String file(String name) {
        Path path = root.resolve("sys/fs/cgroup").resolve(name);
        try {
            return Files.isReadable(path)
                    ? new String(Files.readAllBytes(path), StandardCharsets.UTF_8).trim() : null;
        } catch (IOException e) {
            return null;
        }
    }
}
