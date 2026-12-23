package com.example.chaoslab.service;

import com.example.chaoslab.guard.ChaosProperties;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.Preflight;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 디스크 채우기와 로그 폭탄. chaos.home 아래에만 파일을 만든다. */
@Service
public class StorageScenarios {

    public enum Level { INFO, WARN, ERROR }

    /** FILE은 전용 파일, LOGGER는 이 앱의 로그(외장 WAS면 보통 catalina.out)로 보낸다. */
    public enum Output { FILE, LOGGER }

    private static final Logger flood = LoggerFactory.getLogger("chaos.flood");
    private static final int MB = 1024 * 1024;
    private static final long ROLL_BYTES = 10L * MB;
    private static final int ROLLED_FILES = 2;

    private final ScenarioRunner runner;
    private final Limits limits;
    private final Preflight preflight;
    private final Path disk;
    private final Path log;

    public StorageScenarios(ScenarioRunner runner, Limits limits, Preflight preflight, ChaosProperties properties) {
        this.runner = runner;
        this.limits = limits;
        this.preflight = preflight;
        this.disk = properties.homePath().resolve("disk");
        this.log = properties.homePath().resolve("logs").resolve("flood.log");
    }

    /** 중지하거나 만료되면 파일을 지운다. */
    public Job fill(int sizeMb, int minutes) {
        Limits.require("sizeMb", sizeMb, limits.get(Limits.Key.DISK_MB));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("sizeMb", sizeMb);
        return runner.start(Scenario.DISK_FILL, params, ttl(minutes), job -> {
            Files.createDirectories(disk);
            Path file = disk.resolve("chaos-" + job.getId() + ".tmp");
            byte[] chunk = new byte[MB];
            Random random = new Random();
            int written = 0;
            String outcome = "LIMIT_REACHED";
            try {
                try (OutputStream out = new FileOutputStream(file.toFile())) {
                    while (written < sizeMb && !job.isStopRequested()) {
                        if (preflight.freeMb() <= limits.get(Limits.Key.DISK_MIN_FREE_MB)) {
                            outcome = "RESERVE_REACHED";
                            break;
                        }
                        // 압축하는 파일 시스템에서도 공간을 차지하게 매번 새 값을 쓴다
                        random.nextBytes(chunk);
                        out.write(chunk);
                        written++;
                        job.setResult(disk("GROWING", written));
                    }
                } catch (IOException e) {
                    outcome = "DISK_FULL";
                }
                job.setResult(disk(outcome, written));
                job.hold();
            } finally {
                Files.deleteIfExists(file);
            }
        });
    }

    private Map<String, Object> disk(String outcome, int written) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome);
        result.put("writtenMb", written);
        result.put("freeMb", preflight.freeMb());
        return result;
    }

    /** JVM이 강제로 종료되면 파일이 남을 수 있다. */
    public List<Map<String, Object>> files() throws IOException {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Path file : leftovers()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", file.getFileName().toString());
            item.put("sizeMb", Files.size(file) / MB);
            result.add(item);
        }
        return result;
    }

    public int deleteFiles() throws IOException {
        runner.stopScenario(Scenario.DISK_FILL);
        int deleted = 0;
        for (Path file : leftovers()) {
            deleted += Files.deleteIfExists(file) ? 1 : 0;
        }
        return deleted;
    }

    private List<Path> leftovers() throws IOException {
        List<Path> result = new ArrayList<>();
        if (!Files.isDirectory(disk, LinkOption.NOFOLLOW_LINKS)) {
            return result;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(disk, "chaos-*.tmp")) {
            for (Path file : files) {
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    result.add(file);
                }
            }
        }
        return result;
    }

    public Job flood(int lines, int ratePerSecond, int stackDepth, Level level, Output output) {
        Limits.require("lines", lines, limits.get(Limits.Key.LOG_LINES));
        Limits.require("ratePerSecond", ratePerSecond, 100_000);
        Limits.require("stackDepth", stackDepth, 0, 100);
        long seconds = lines / ratePerSecond + 1L;
        int maxSeconds = limits.get(Limits.Key.JOB_MINUTES) * 60;
        Limits.require("걸리는 시간(초)", (int) seconds, maxSeconds);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("lines", lines);
        params.put("ratePerSecond", ratePerSecond);
        params.put("stackDepth", stackDepth);
        params.put("level", level);
        params.put("output", output);
        // 디스크가 느리면 정한 속도를 못 낼 수 있어 여유를 둔다
        return runner.start(Scenario.LOG_FLOOD, params, Math.min(maxSeconds, seconds * 2 + 30),
                job -> write(job, lines, ratePerSecond, stackDepth, level, output));
    }

    private void write(Job job, int lines, int rate, int stackDepth, Level level, Output output) throws Exception {
        String stack = stack(stackDepth);
        long maxBytes = limits.get(Limits.Key.LOG_MB) * (long) MB;
        long bytes = 0;
        int done = 0;
        String outcome = "DONE";
        long start = System.nanoTime();
        try (RollingFile file = output == Output.FILE ? new RollingFile(log) : null) {
            while (done < lines && !job.isStopRequested()) {
                String message = "chaos log flood " + job.getId() + " line " + (done + 1) + stack;
                if (file != null) {
                    bytes += file.write(OffsetDateTime.now() + " " + level + " " + message + "\n");
                } else {
                    log(level, message);
                    bytes += message.length() + 100;
                }
                done++;
                if (bytes >= maxBytes) {
                    outcome = "LIMIT_REACHED";
                    break;
                }
                long ahead = done * 1000L / rate - (System.nanoTime() - start) / 1_000_000;
                if (ahead > 20) {
                    job.setResult(logged("WRITING", done, bytes));
                    Thread.sleep(ahead);
                }
            }
        } finally {
            job.setResult(logged(job.isStopRequested() ? "STOPPED" : outcome, done, bytes));
        }
    }

    private static Map<String, Object> logged(String outcome, int lines, long bytes) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("outcome", outcome);
        result.put("lines", lines);
        result.put("writtenMb", bytes / MB);
        return result;
    }

    private static void log(Level level, String message) {
        if (level == Level.INFO) {
            flood.info(message);
        } else if (level == Level.WARN) {
            flood.warn(message);
        } else {
            flood.error(message);
        }
    }

    private static String stack(int depth) {
        if (depth == 0) {
            return "";
        }
        StackTraceElement[] elements = new StackTraceElement[depth];
        for (int i = 0; i < depth; i++) {
            elements[i] = new StackTraceElement("com.example.chaoslab.flood.Layer" + i, "call", "Layer" + i + ".java", i + 1);
        }
        Exception sample = new IllegalStateException("chaos sample exception");
        sample.setStackTrace(elements);
        StringWriter text = new StringWriter();
        sample.printStackTrace(new PrintWriter(text, true));
        return "\n" + text.toString().trim();
    }

    /** 10MB마다 넘기고 두 개까지만 남긴다. */
    private static final class RollingFile implements AutoCloseable {
        private final Path path;
        private OutputStream out;
        private long size;

        RollingFile(Path path) throws IOException {
            this.path = path;
            Files.createDirectories(path.getParent());
            this.size = Files.exists(path) ? Files.size(path) : 0;
            this.out = open();
        }

        private OutputStream open() throws IOException {
            return new BufferedOutputStream(new FileOutputStream(path.toFile(), true), 64 * 1024);
        }

        int write(String line) throws IOException {
            if (size >= ROLL_BYTES) {
                out.close();
                for (int i = ROLLED_FILES - 1; i >= 0; i--) {
                    Path from = i == 0 ? path : path.resolveSibling(path.getFileName() + "." + i);
                    if (Files.exists(from)) {
                        Files.move(from, path.resolveSibling(path.getFileName() + "." + (i + 1)),
                                StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                size = 0;
                out = open();
            }
            byte[] bytes = line.getBytes(StandardCharsets.UTF_8);
            out.write(bytes);
            size += bytes.length;
            return bytes.length;
        }

        @Override
        public void close() throws IOException {
            out.close();
        }
    }

    private long ttl(int minutes) {
        return Limits.require("minutes", minutes, limits.get(Limits.Key.JOB_MINUTES)) * 60L;
    }
}
