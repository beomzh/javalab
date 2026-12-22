package com.example.chaoslab.guard;

import com.example.chaoslab.env.RuntimeEnvironment;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 1회 실행 상한. 외장 WAS는 서버를 다른 앱과 나눠 쓰므로 낮게 잡는다. */
@Component
public class Limits {

    private final int cpuThreads;
    private final int cpuSeconds;

    public Limits(ChaosProperties properties, RuntimeEnvironment runtime) {
        int cores = Runtime.getRuntime().availableProcessors();
        boolean was = runtime.isExternalWas();
        ChaosProperties.Limits custom = properties.getLimits();
        this.cpuThreads = pick("cpu-threads", custom.getCpuThreads(), was ? Math.max(1, cores / 2) : cores * 2);
        this.cpuSeconds = pick("cpu-seconds", custom.getCpuSeconds(), was ? 60 : 300);
    }

    private static int pick(String name, Integer custom, int fallback) {
        if (custom != null && custom < 1) {
            throw new IllegalArgumentException("chaos.limits." + name + "는 1 이상이어야 합니다");
        }
        return custom == null ? fallback : custom;
    }

    /** 상한을 넘으면 값을 몰래 줄이지 않고 거부한다. */
    public static int require(String name, int value, int max) {
        if (value < 1 || value > max) {
            throw ChaosException.limit(name + "는 1 이상 " + max + " 이하여야 합니다 (받은 값: " + value + ")");
        }
        return value;
    }

    public int cpuThreads() {
        return cpuThreads;
    }

    public int cpuSeconds() {
        return cpuSeconds;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cpuThreads", cpuThreads);
        result.put("cpuSeconds", cpuSeconds);
        return result;
    }
}
