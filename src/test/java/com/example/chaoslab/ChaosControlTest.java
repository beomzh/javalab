package com.example.chaoslab;

import com.example.chaoslab.job.ControlServer;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.JobRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 워커를 하나로 줄여, 워커가 모두 막힌 상황에서도 제어 포트로 멈출 수 있는지 본다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.profiles.active=chaos", "server.tomcat.threads.max=1", "server.tomcat.threads.min-spare=1",
        "chaos.token=" + ChaosControlTest.TOKEN, "chaos.control.port=0",
        "chaos.home=${java.io.tmpdir}/chaos-lab-test"})
@Import(ChaosControlTest.Blocker.class)
class ChaosControlTest {

    static final String TOKEN = "test-token-0123456789";

    @TestConfiguration
    @RestController
    static class Blocker {
        static final CountDownLatch ENTERED = new CountDownLatch(1);
        static final CountDownLatch RELEASE = new CountDownLatch(1);

        @GetMapping("/test/block")
        public String block() throws InterruptedException {
            ENTERED.countDown();
            RELEASE.await(30, TimeUnit.SECONDS);
            return "";
        }
    }

    @Autowired
    Environment environment;
    @Autowired
    ControlServer control;
    @Autowired
    JobRegistry jobs;

    @AfterEach
    void stop() {
        jobs.stop(jobs.running());
    }

    @Test
    void refusesWithoutToken() throws IOException {
        assertThat(Http.call("GET", port(), "/api/system/info").status).isEqualTo(401);
        assertThat(Http.call("GET", port(), "/api;x=1/system/info").status).isNotEqualTo(200);
        assertThat(Http.call("GET", port(), "/unknown").status).isEqualTo(401);
        assertThat(Http.call("POST", control.port(), "/stop-all", "X-Chaos-Client", "t").status).isEqualTo(401);
        assertThat(Http.call("GET", control.port(), "/").status).isEqualTo(200);
    }

    @Test
    void stopsFromServicePort() throws IOException {
        assertThat(call("POST", port(), "/api/cpu/spike?threads=1&seconds=30").status).isEqualTo(200);
        assertThat(call("POST", port(), "/api/cpu/spike?threads=1&seconds=30").body).contains("ALREADY_RUNNING");

        Http reset = call("POST", port(), "/api/reset");

        assertThat(reset.body).contains("\"restartRequired\":false", "cpu-spike-");
        assertThat(jobs.list().get(0).getState()).isEqualTo(Job.State.STOPPED);
        assertThat(burningThreads()).isZero();
        assertThat(call("GET", port(), "/api/audit").body).contains("\"event\":\"START\"", "\"operator\":\"tester\"");
    }

    @Test
    void stopsFromControlPortWhenEveryWorkerIsBlocked() throws Exception {
        assertThat(call("POST", port(), "/api/cpu/spike?threads=1&seconds=30").status).isEqualTo(200);
        Thread blocked = new Thread(() -> {
            try {
                call("GET", port(), "/test/block");
            } catch (IOException e) {
                // 결과는 보지 않는다
            }
        });
        blocked.start();
        assertThat(Blocker.ENTERED.await(10, TimeUnit.SECONDS)).isTrue();
        try {
            assertThat(call("GET", control.port(), "/status").body).contains("cpu-spike-");
            assertThat(call("POST", control.port(), "/stop-all").body).contains("\"restartRequired\":false");
            assertThat(jobs.running()).isEmpty();
            assertThat(burningThreads()).isZero();
        } finally {
            Blocker.RELEASE.countDown();
            blocked.join(10_000);
        }
    }

    @Test
    void rejectsValuesOverLimit() throws IOException {
        Http over = call("POST", port(), "/api/cpu/spike?threads=1&seconds=99999");
        assertThat(over.status).isEqualTo(400);
        assertThat(over.body).contains("LIMIT_EXCEEDED");
        assertThat(call("POST", port(), "/api/cpu/spike?threads=x&seconds=1").body).contains("BAD_REQUEST");
        assertThat(call("POST", port(), "/api/cpu/spike?threads=1").body).contains("BAD_REQUEST");
        assertThat(jobs.running()).isEmpty();
    }

    @Test
    void unlocksAndLocks() throws IOException {
        assertThat(call("GET", port(), "/api/system/info").body).contains("\"mode\":\"LOCKED\"");
        assertThat(call("POST", port(), "/api/chaos/unlock").body).contains("\"mode\":\"UNLOCKED\"");
        call("POST", port(), "/api/cpu/spike?threads=1&seconds=30");
        assertThat(call("POST", port(), "/api/chaos/lock").body).contains("cpu-spike-");
        assertThat(jobs.running()).isEmpty();
        assertThat(call("GET", port(), "/api/system/preflight").body).contains("\"status\":\"READY\"");
    }

    private static long burningThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("chaos-cpu-spike")).count();
    }

    private int port() {
        return environment.getRequiredProperty("local.server.port", Integer.class);
    }

    private Http call(String method, int port, String path) throws IOException {
        return Http.call(method, port, path,
                "X-Chaos-Token", TOKEN, "X-Chaos-Client", "test", "X-Operator", "tester");
    }
}
