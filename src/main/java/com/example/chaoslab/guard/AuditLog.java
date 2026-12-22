package com.example.chaoslab.guard;

import com.example.chaoslab.util.JsonCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 실행 이력. JVM이 죽어도 원인이 남도록 실행 전에 파일에 쓴다. */
@Component
public class AuditLog {

    private static final Logger log = LoggerFactory.getLogger(AuditLog.class);
    private static final int RECENT = 200;
    private static final long MAX_BYTES = 10L * 1024 * 1024;

    private final Path file;
    private final JsonCodec json;
    private final long maxBytes;
    private final Deque<Map<String, Object>> recent = new ArrayDeque<>();

    @Autowired
    public AuditLog(ChaosProperties properties, JsonCodec json) {
        this(home(properties).resolve("logs").resolve("audit.log"), json, MAX_BYTES);
    }

    AuditLog(Path file, JsonCodec json, long maxBytes) {
        this.file = file.toAbsolutePath();
        this.json = json;
        this.maxBytes = maxBytes;
        log.info("실행 이력 파일: {}", this.file);
    }

    private static Path home(ChaosProperties properties) {
        String home = properties.getHome();
        return home == null || home.trim().isEmpty()
                ? Paths.get(System.getProperty("java.io.tmpdir"), "chaos-lab") : Paths.get(home);
    }

    /** 기록하지 못하면 예외를 던진다. 이력 없이 장애를 일으키지 않기 위해서다. */
    public void requireRecord(String event, Caller caller, String scenario, String jobId, Object detail) {
        try {
            append(event, caller, scenario, jobId, detail);
        } catch (IOException e) {
            log.error("실행 이력을 쓰지 못해 실행을 거부합니다: {}", file, e);
            throw new ChaosException(500, "AUDIT_FAILED", "실행 이력을 쓸 수 없어 실행하지 않았습니다. 서버 로그를 확인하세요");
        }
    }

    /** 중지와 결과 기록용. 쓰지 못해도 진행을 막지 않는다. */
    public void record(String event, Caller caller, String scenario, String jobId, Object detail) {
        try {
            append(event, caller, scenario, jobId, detail);
        } catch (IOException e) {
            log.error("실행 이력을 쓰지 못했습니다: {} {} {}", event, scenario, jobId, e);
        }
    }

    private synchronized void append(String event, Caller caller, String scenario, String jobId, Object detail)
            throws IOException {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("time", OffsetDateTime.now().toString());
        entry.put("event", event);
        entry.put("operator", caller.getOperator());
        entry.put("ip", caller.getIp());
        entry.put("scenario", scenario);
        entry.put("jobId", jobId);
        entry.put("detail", detail);
        recent.addFirst(entry);
        if (recent.size() > RECENT) {
            recent.removeLast();
        }
        Files.createDirectories(file.getParent());
        if (Files.exists(file) && Files.size(file) > maxBytes) {
            Files.move(file, file.resolveSibling(file.getFileName() + ".1"), StandardCopyOption.REPLACE_EXISTING);
        }
        // 중지할 때는 스레드가 인터럽트된 상태다. Java 8의 Files.write는 그때 실패해 종료 기록이 사라진다
        try (OutputStream out = new FileOutputStream(file.toFile(), true)) {
            out.write((json.write(entry) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    public synchronized List<Map<String, Object>> recent() {
        return new ArrayList<>(recent);
    }
}
