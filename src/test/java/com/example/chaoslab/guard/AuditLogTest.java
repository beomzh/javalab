package com.example.chaoslab.guard;

import com.example.chaoslab.util.JsonCodec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditLogTest {

    private static final JsonCodec PLAIN = new JsonCodec() {
        @Override
        public String write(Object value) {
            return String.valueOf(value);
        }

        @Override
        public Object read(String json) {
            throw new UnsupportedOperationException();
        }
    };

    @Test
    void writesOneLinePerEventAndRotates(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("logs/audit.log");
        AuditLog audit = new AuditLog(file, PLAIN, 10);
        audit.requireRecord("START", Caller.of("kim", "1.2.3.4"), "cpu-spike", "id-1", null);
        assertThat(Files.readAllLines(file)).hasSize(1).first().asString().contains("kim", "1.2.3.4", "id-1");
        audit.requireRecord("END", Caller.SYSTEM, "cpu-spike", "id-1", null);
        assertThat(Files.readAllLines(file)).hasSize(1);
        assertThat(dir.resolve("logs/audit.log.1")).exists();
        assertThat(audit.recent()).hasSize(2);
        assertThat(audit.recent().get(0)).containsEntry("event", "END");
    }

    @Test
    void refusesToRunWithoutRecord(@TempDir Path dir) throws IOException {
        Path blocked = Files.createFile(dir.resolve("file"));
        AuditLog audit = new AuditLog(blocked.resolve("audit.log"), PLAIN, 10);
        assertThatThrownBy(() -> audit.requireRecord("START", Caller.SYSTEM, "x", "id", null))
                .isInstanceOf(ChaosException.class);
        audit.record("STOP", Caller.SYSTEM, "x", "id", null);
    }

    @Test
    void writesEvenWhenInterrupted(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("audit.log");
        AuditLog audit = new AuditLog(file, PLAIN, 1000);
        Thread.currentThread().interrupt();
        try {
            audit.record("END", Caller.SYSTEM, "x", "id", null);
        } finally {
            // 인터럽트 상태는 그대로 남아 있어야 한다
            assertThat(Thread.interrupted()).isTrue();
        }
        assertThat(new String(Files.readAllBytes(file), "UTF-8")).contains("END");
    }
}
