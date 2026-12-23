package com.example.chaoslab;

import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.JobRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** 자원을 실제로 고갈시키는 확인은 제한된 컨테이너에서 scripts/verify-fault.sh로 한다. 여기서는 작은 값만 쓴다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=chaos", "chaos.control.port=0", "chaos.limits.concurrent-delays=1",
        "chaos.limits.payload-mb=2", "chaos.home=${java.io.tmpdir}/chaos-lab-test"})
class FaultScenarioTest {

    @Autowired
    Environment environment;
    @Autowired
    JobRegistry jobs;

    @BeforeEach
    void unlock() throws IOException {
        assertThat(post("/api/chaos/unlock").status).isEqualTo(200);
    }

    @AfterEach
    void stop() {
        jobs.stop(jobs.running());
    }

    @Test
    void refusesHighRiskWhileLocked() throws IOException {
        post("/api/chaos/lock");
        for (String path : new String[]{"/api/jvm/heap/exhaust?maxMb=1", "/api/jvm/heap/leak?maxMb=1",
                "/api/jvm/metaspace?maxClasses=1", "/api/jvm/direct?maxMb=1", "/api/thread/starve?count=1&seconds=1",
                "/api/thread/create?count=1", "/api/thread/deadlock", "/api/io/disk/fill?sizeMb=1"}) {
            assertThat(post(path).body).as(path).contains("CHAOS_LOCKED");
        }
        assertThat(jobs.running()).isEmpty();
    }

    @Test
    void rejectsValuesOverLimit() throws IOException {
        for (String path : new String[]{"/api/jvm/heap/exhaust?maxMb=999999", "/api/jvm/direct?maxMb=0",
                "/api/thread/create?count=999999", "/api/io/log/flood?lines=999999999",
                "/api/io/log/flood?lines=100000&ratePerSecond=1", "/api/jvm/stackoverflow?depth=-1"}) {
            assertThat(post(path).status).as(path).isEqualTo(400);
        }
        assertThat(jobs.running()).isEmpty();
    }

    @Test
    void holdsHeapUntilCleared() throws Exception {
        for (String shape : new String[]{"BYTES", "OBJECTS"}) {
            assertThat(post("/api/jvm/heap/leak?maxMb=4&intervalMs=0&shape=" + shape).status).isEqualTo(200);
            waitForResult("LIMIT_REACHED");
            assertThat(jobs.running()).hasSize(1);
            assertThat(post("/api/jvm/heap/clear").body).contains("\"beforeMb\"", "\"afterMb\"");
            assertThat(jobs.running()).isEmpty();
        }
    }

    @Test
    void overflowsStackWithoutHurtingTheApp() throws Exception {
        post("/api/jvm/stackoverflow");
        waitForResult("STACK_OVERFLOW");
        post("/api/jvm/stackoverflow?depth=10");
        waitForResult("DEPTH_REACHED");
        assertThat(jobs.list().get(0).snapshot().get("result").toString()).contains("depth=10");
    }

    @Test
    void detectsAndReleasesDeadlock() throws Exception {
        String id = "chaos-deadlock-";
        assertThat(post("/api/thread/deadlock").status).isEqualTo(200);
        String dump = "";
        for (int i = 0; i < 50 && !dump.contains(id); i++) {
            Thread.sleep(100);
            dump = deadlocked();
        }
        assertThat(dump).contains(id);
        jobs.stop(jobs.running());
        assertThat(jobs.running()).isEmpty();
        assertThat(deadlocked()).doesNotContain(id);
    }

    private String deadlocked() throws IOException {
        String body = get("/api/thread/dump").body;
        return body.substring(body.indexOf("\"deadlocked\""), body.indexOf("\"text\""));
    }

    @Test
    void createsAndRemovesThreads() throws Exception {
        assertThat(post("/api/thread/create?count=5").status).isEqualTo(200);
        waitForResult("LIMIT_REACHED");
        assertThat(created()).isEqualTo(6);
        jobs.stop(jobs.running());
        assertThat(created()).isZero();
    }

    private static long created() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("chaos-thread-create")).count();
    }

    @Test
    void writesRequestedLogLines() throws Exception {
        assertThat(post("/api/io/log/flood?lines=50&ratePerSecond=1000&stackDepth=3&level=ERROR").status).isEqualTo(200);
        waitForResult("DONE");
        assertThat(jobs.list().get(0).snapshot().get("result").toString()).contains("lines=50");
    }

    @Test
    void answersWithRequestedStatusAndSize() throws IOException {
        assertThat(get("/api/web/status/418").status).isEqualTo(418);
        assertThat(get("/api/web/status/204").body).isEmpty();
        assertThat(get("/api/web/status/600").status).isEqualTo(400);
        Http payload = get("/api/web/payload?sizeMb=1");
        assertThat(payload.body).hasSize(1024 * 1024).startsWith("{\"data\":\"").endsWith("\"}");
        assertThat(get("/api/web/payload?sizeMb=3").status).isEqualTo(400);
        assertThat(get("/api/web/download?sizeMb=1").header("Content-Length")).isEqualTo("1048576");
        // "abc"의 SHA-256
        assertThat(Http.send("POST", port(), "/api/web/upload", "abc", "X-Chaos-Client", "t",
                "Content-Type", "application/octet-stream").body)
                .contains("\"bytes\":3", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void limitsConcurrentDelays() throws Exception {
        Thread slow = new Thread(() -> {
            try {
                get("/api/web/delay?seconds=3");
            } catch (IOException e) {
                // 결과는 보지 않는다
            }
        });
        slow.start();
        int status = 200;
        for (int i = 0; i < 20 && status == 200; i++) {
            Thread.sleep(100);
            // 0초는 자리를 차지하지 않으므로 1초로 확인한다
            status = get("/api/web/delay?seconds=1").status;
        }
        slow.join();
        assertThat(status).isEqualTo(503);
        assertThat(get("/api/web/delay?seconds=0").status).isEqualTo(200);
    }

    @Test
    void hidesInternalHoldPath() throws IOException {
        assertThat(get("/api/thread/hold?key=x").status).isEqualTo(404);
    }

    private void waitForResult(String outcome) throws InterruptedException {
        Object result = null;
        for (int i = 0; i < 100; i++) {
            Job job = jobs.list().get(0);
            result = job.snapshot().get("result");
            if (String.valueOf(result).contains("outcome=" + outcome)) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(String.valueOf(result)).contains(outcome);
    }

    private Http post(String path) throws IOException {
        return Http.call("POST", port(), path, "X-Chaos-Client", "t");
    }

    private Http get(String path) throws IOException {
        return Http.call("GET", port(), path, "X-Chaos-Client", "t");
    }

    private int port() {
        return environment.getRequiredProperty("local.server.port", Integer.class);
    }
}
