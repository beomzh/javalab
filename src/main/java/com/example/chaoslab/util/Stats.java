package com.example.chaoslab.util;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** 응답 시간 요약(ms). */
public final class Stats {

    private Stats() {
    }

    public static Map<String, Object> of(Collection<Double> millis) {
        if (millis.isEmpty()) {
            return null;
        }
        double[] sorted = millis.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        double sum = 0;
        for (double value : sorted) {
            sum += value;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("min", sorted[0]);
        result.put("avg", Math.round(sum / sorted.length * 100) / 100.0);
        result.put("p95", sorted[(int) Math.ceil(sorted.length * 0.95) - 1]);
        result.put("max", sorted[sorted.length - 1]);
        return result;
    }
}
