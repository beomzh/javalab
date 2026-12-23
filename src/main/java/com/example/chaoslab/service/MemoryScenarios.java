package com.example.chaoslab.service;

import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 메모리 영역별 고갈. OutOfMemoryError가 나면 잡아 둔 메모리를 바로 놓아 앱이 다시 응답하게 하고,
 * 상한에 먼저 닿으면 중지할 때까지 붙잡아 덤프를 뜰 수 있게 한다.
 */
@Service
public class MemoryScenarios {

    public enum Shape { BYTES, OBJECTS }

    private static final int MB = 1024 * 1024;
    private static final int OBJECT_BYTES = 500;

    private final ScenarioRunner runner;
    private final Limits limits;

    public MemoryScenarios(ScenarioRunner runner, Limits limits) {
        this.runner = runner;
        this.limits = limits;
    }

    /** 덤프에서 찾아볼 수 있게 이름 있는 객체로 만든다. */
    @SuppressWarnings("unused")
    private static final class LeakedOrder {
        private final long id;
        private final String customer;
        private final byte[] payload = new byte[OBJECT_BYTES - 120];
        private final LeakedOrder previous;

        LeakedOrder(long id, LeakedOrder previous) {
            this.id = id;
            this.customer = "customer-" + id;
            this.previous = previous;
        }
    }

    /** 한 번에 chunkKb씩 늘린다. 늘어난 양을 돌려주는 동작만 영역마다 다르다. */
    private interface Step {
        /** 새로 잡은 KB. */
        int grow(List<Object> held) throws Exception;
    }

    public Job heap(Shape shape, int chunkKb, int intervalMs, int maxMb, int minutes) {
        Limits.require("chunkKb", chunkKb, 10 * 1024);
        Limits.require("intervalMs", intervalMs, 0, 10_000);
        Limits.require("maxMb", maxMb, limits.get(Limits.Key.HEAP_MB));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("shape", shape);
        params.put("chunkKb", chunkKb);
        params.put("intervalMs", intervalMs);
        params.put("maxMb", maxMb);
        return start(Scenario.HEAP, params, minutes, maxMb, intervalMs, held -> {
            if (shape == Shape.BYTES) {
                held.add(new byte[chunkKb * 1024]);
                return chunkKb;
            }
            LeakedOrder last = held.isEmpty() ? null : (LeakedOrder) held.get(held.size() - 1);
            for (int i = 0; i < Math.max(1, chunkKb * 1024 / OBJECT_BYTES); i++) {
                last = new LeakedOrder(held.size(), last);
                held.add(last);
            }
            return chunkKb;
        });
    }

    public Job direct(int chunkMb, int maxMb, int minutes) {
        Limits.require("chunkMb", chunkMb, 64);
        Limits.require("maxMb", maxMb, limits.get(Limits.Key.DIRECT_MB));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("chunkMb", chunkMb);
        params.put("maxMb", maxMb);
        return start(Scenario.DIRECT, params, minutes, maxMb, 0, held -> {
            held.add(ByteBuffer.allocateDirect(chunkMb * MB));
            return chunkMb * 1024;
        });
    }

    private Job start(Scenario scenario, Map<String, Object> params, int minutes, int maxMb, int intervalMs, Step step) {
        return runner.start(scenario, params, ttl(minutes), job -> {
            List<Object> held = new ArrayList<>();
            long kb = 0;
            try {
                while (kb < maxMb * 1024L && !job.isStopRequested()) {
                    kb += step.grow(held);
                    job.setResult(progress("GROWING", kb));
                    if (intervalMs > 0) {
                        Thread.sleep(intervalMs);
                    }
                }
                job.setResult(progress("LIMIT_REACHED", kb));
                job.hold();
            } catch (OutOfMemoryError e) {
                held.clear();
                Map<String, Object> result = progress("OUT_OF_MEMORY", kb);
                result.put("message", String.valueOf(e.getMessage()));
                job.setResult(result);
            } finally {
                held.clear();
                if (scenario == Scenario.DIRECT) {
                    // Direct 메모리는 버퍼 객체가 GC될 때 풀린다
                    held = null;
                    System.gc();
                }
            }
        });
    }

    private static Map<String, Object> progress(String outcome, long kb) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome);
        result.put("allocatedMb", kb / 1024);
        return result;
    }

    public Job metaspace(int maxClasses, int minutes) {
        Limits.require("maxClasses", maxClasses, limits.get(Limits.Key.METASPACE_CLASSES));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("maxClasses", maxClasses);
        byte[] template = template();
        return runner.start(Scenario.METASPACE, params, ttl(minutes), job -> {
            List<Class<?>> held = new ArrayList<>();
            try {
                while (held.size() < maxClasses && !job.isStopRequested()) {
                    held.add(new TemplateLoader().define(template));
                    if (held.size() % 100 == 0) {
                        job.setResult(classes("GROWING", held.size()));
                    }
                }
                job.setResult(classes("LIMIT_REACHED", held.size()));
                job.hold();
            } catch (OutOfMemoryError e) {
                int count = held.size();
                held.clear();
                Map<String, Object> result = classes("OUT_OF_MEMORY", count);
                result.put("message", String.valueOf(e.getMessage()));
                job.setResult(result);
            } finally {
                held.clear();
            }
        });
    }

    private static Map<String, Object> classes(String outcome, int count) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome);
        result.put("classes", count);
        return result;
    }

    /** 같은 클래스라도 로더가 다르면 Metaspace를 새로 쓴다. 부모가 없어 앱의 클래스로더를 붙잡지 않는다. */
    private static final class TemplateLoader extends ClassLoader {
        TemplateLoader() {
            super(null);
        }

        Class<?> define(byte[] bytes) {
            Class<?> type = defineClass(null, bytes, 0, bytes.length);
            resolveClass(type);
            return type;
        }
    }

    private static byte[] template() {
        try (InputStream in = MetaspaceTemplate.class.getResourceAsStream("MetaspaceTemplate.class")) {
            if (in == null) {
                throw new IOException("MetaspaceTemplate.class가 없습니다");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("클래스 파일을 읽지 못했습니다", e);
        }
    }

    public Job stackOverflow(int depth) {
        Limits.require("depth", depth, 0, 1_000_000);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("depth", depth);
        return runner.start(Scenario.STACK_OVERFLOW, params, 60, job -> {
            int[] reached = new int[1];
            Map<String, Object> result = new LinkedHashMap<>();
            try {
                recurse(reached, depth == 0 ? Integer.MAX_VALUE : depth);
                result.put("outcome", "DEPTH_REACHED");
            } catch (StackOverflowError e) {
                result.put("outcome", "STACK_OVERFLOW");
            }
            result.put("depth", reached[0]);
            job.setResult(result);
        });
    }

    private static void recurse(int[] reached, int depth) {
        if (++reached[0] < depth) {
            recurse(reached, depth);
        }
    }

    public Map<String, Object> gc() {
        return runner.once(Scenario.GC, MemoryScenarios::collect);
    }

    /** 붙잡은 메모리를 놓고 GC 전후를 비교한다. */
    public Map<String, Object> clear() {
        long before = used();
        runner.stopScenario(Scenario.HEAP);
        Map<String, Object> result = gc();
        result.put("beforeMb", before / MB);
        return result;
    }

    private static Map<String, Object> collect() {
        long before = used();
        long count = collections();
        System.gc();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("beforeMb", before / MB);
        result.put("afterMb", used() / MB);
        result.put("collections", collections() - count);
        return result;
    }

    private static long used() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static long collections() {
        long total = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            total += Math.max(0, gc.getCollectionCount());
        }
        return total;
    }

    private long ttl(int minutes) {
        return Limits.require("minutes", minutes, limits.get(Limits.Key.JOB_MINUTES)) * 60L;
    }
}
