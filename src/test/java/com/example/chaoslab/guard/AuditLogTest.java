package com.example.chaoslab.guard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditLogTest {

    @Test
    void writesOneLinePerEventAndRotates(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("logs/audit.log");
        AuditLog audit = new AuditLog(file, String::valueOf, 10);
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
        AuditLog audit = new AuditLog(blocked.resolve("audit.log"), String::valueOf, 10);
        assertThatThrownBy(() -> audit.requireRecord("START", Caller.SYSTEM, "x", "id", null))
                .isInstanceOf(ChaosException.class);
        audit.record("STOP", Caller.SYSTEM, "x", "id", null);
    }
}
