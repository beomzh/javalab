package com.example.chaoslab.guard;

import com.example.chaoslab.env.RuntimeEnvironment;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 1회 실행 상한. 외장 WAS는 서버를 다른 앱과 나눠 쓰므로 낮게 잡는다. */
@Component
public class Limits {

    private static final int CORES = Runtime.getRuntime().availableProcessors();

    /** 설정 이름은 chaos.limits.cpu-threads처럼 소문자와 하이픈으로 쓴다. */
    public enum Key {
        CPU_THREADS(CORES * 2, Math.max(1, CORES / 2)),
        CPU_SECONDS(300, 60),
        JOB_MINUTES(60, 30),
        DELAY_SECONDS(300, 60),
        CONCURRENT_DELAYS(100, 10),
        HEAP_MB(2048, 2048),
        DIRECT_MB(2048, 2048),
        METASPACE_CLASSES(100_000, 100_000),
        THREADS(2000, 500),
        STARVE_REQUESTS(1000, 500),
        DISK_MB(1024, 256),
        /** 디스크를 채울 때 남겨 두는 공간. */
        DISK_MIN_FREE_MB(2048, 10_240),
        LOG_LINES(100_000, 10_000),
        LOG_MB(200, 50),
        PAYLOAD_MB(100, 50),
        CALL_COUNT(1000, 1000),
        CALL_CONCURRENCY(50, 10),
        CALL_SECONDS(60, 60);

        private final int standalone;
        private final int externalWas;

        Key(int standalone, int externalWas) {
            this.standalone = standalone;
            this.externalWas = externalWas;
        }
    }

    private final Map<Key, Integer> values = new EnumMap<>(Key.class);

    public Limits(ChaosProperties properties, RuntimeEnvironment runtime) {
        for (Key key : Key.values()) {
            values.put(key, runtime.isExternalWas() ? key.externalWas : key.standalone);
        }
        properties.getLimits().forEach((name, value) -> {
            if (value == null || value < 1) {
                throw new IllegalArgumentException("chaos.limits." + name + "는 1 이상이어야 합니다");
            }
            values.put(find(name), value);
        });
    }

    private static Key find(String name) {
        for (Key key : Key.values()) {
            if (plain(key.name()).equals(plain(name))) {
                return key;
            }
        }
        throw new IllegalArgumentException("알 수 없는 상한입니다: chaos.limits." + name);
    }

    /** 환경 변수로 넣으면 하이픈이 사라지므로 구분 기호를 빼고 비교한다. */
    private static String plain(String name) {
        return name.replaceAll("[-_]", "").toLowerCase(Locale.ROOT);
    }

    /** 범위를 벗어나면 값을 몰래 줄이지 않고 거부한다. */
    public static int require(String name, int value, int min, int max) {
        if (value < min || value > max) {
            throw ChaosException.limit(name + "는 " + min + " 이상 " + max + " 이하여야 합니다 (받은 값: " + value + ")");
        }
        return value;
    }

    public static int require(String name, int value, int max) {
        return require(name, value, 1, max);
    }

    public int get(Key key) {
        return values.get(key);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            StringBuilder name = new StringBuilder();
            for (String part : key.name().toLowerCase(Locale.ROOT).split("_")) {
                name.append(name.length() == 0 ? part : part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1));
            }
            result.put(name.toString(), value);
        });
        return result;
    }
}
