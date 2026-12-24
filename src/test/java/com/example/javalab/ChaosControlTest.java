package com.example.javalab;

import com.example.javalab.guard.ChaosProperties;
import com.example.javalab.guard.Preflight;
import com.example.javalab.job.ControlServer;
import com.example.javalab.job.Job;
import com.example.javalab.job.JobRegistry;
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
import java.net.InetAddress;
import java.net.ServerSocket;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 워커를 하나로 줄여, 워커가 모두 막힌 상황에서도 제어 포트로 멈출 수 있는지 본다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.tomcat.threads.max=1", "server.tomcat.threads.min-spare=1",
        "chaos.control.port=0",
        "chaos.home=${java.io.tmpdir}/javalab-test"})
@Import(ChaosControlTest.Blocker.class)
class ChaosControlTest {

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
    @Autowired
    Preflight preflight;

    @AfterEach
    void stop() {
        jobs.stop(jobs.running());
    }

    @Test
    void refusesRequestsFromOtherSites() throws IOException {
        assertThat(Http.call("POST", port(), "/api/reset").body).contains("CLIENT_HEADER_REQUIRED");
        assertThat(Http.call("POST", control.port(), "/stop-all").body).contains("CLIENT_HEADER_REQUIRED");
        assertThat(Http.call("POST", port(), "/api;x=1/reset").status).isNotEqualTo(200);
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
    void runsHighRiskWithoutAnySetting() throws IOException {
        assertThat(call("POST", port(), "/api/thread/deadlock").body).contains("\"state\":\"RUNNING\"");
        assertThat(call("GET", port(), "/api/system/preflight").body).contains("\"status\":\"READY\"");
    }

    @Test
    void movesControlPortWhenStarvingWas() throws Exception {
        int before = control.port();
        try (ServerSocket used = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            assertThat(starve(used.getLocalPort()).body).contains("CONTROL_PORT_FAILED");
        }
        assertThat(starve(port()).body).contains("BAD_REQUEST");
        assertThat(starve(0).body).contains("LIMIT_EXCEEDED");
        // 열지 못하면 쓰던 포트가 그대로 남는다
        assertThat(control.port()).isEqualTo(before);
        assertThat(call("GET", before, "/status").status).isEqualTo(200);
        assertThat(jobs.running()).isEmpty();

        int chosen = freePort();
        assertThat(starve(chosen).body).contains("\"controlPort\":" + chosen);
        assertThat(call("GET", chosen, "/status").body).contains("thread-starve-");
        assertThat(call("POST", chosen, "/stop-all").body).contains("\"restartRequired\":false");
        assertThat(jobs.running()).isEmpty();
        assertThatThrownBy(() -> call("GET", before, "/status")).isInstanceOf(IOException.class);
        assertThat(call("GET", port(), "/api/system/info").body).contains("\"available\":true,\"port\":" + chosen);
    }

    @Test
    void opensControlPortLaterWhenItWasTakenAtStart() throws Exception {
        ChaosProperties properties = new ChaosProperties();
        properties.getControl().setPort(control.port());
        ControlServer late = new ControlServer(properties, null, jobs, null, preflight);
        try {
            assertThat(late.snapshot()).containsEntry("available", false);
            late.open(freePort());
            assertThat(late.snapshot()).containsEntry("available", true).containsEntry("problem", null);
            assertThat(Http.call("GET", late.port(), "/").status).isEqualTo(200);
        } finally {
            late.destroy();
        }
    }

    private Http starve(int controlPort) throws IOException {
        return call("POST", port(), "/api/thread/starve?count=3&seconds=30&controlPort=" + controlPort);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        }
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
                "X-Chaos-Client", "test", "X-Operator", "tester");
    }
}
