package com.example.chaoslab;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** 닿을 수 없는 DB를 지정해 DB가 꺼져 있어도 앱이 뜨는지 함께 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/none",
        "chaos.control.port=0", "chaos.home=${java.io.tmpdir}/chaos-lab-test"})
class SystemInfoTest {

    @Autowired
    Environment environment;

    @Test
    void returnsInfoWithoutDatabase() throws IOException {
        Http response = get("/api/system/info", "abc-1");

        assertThat(response.status).isEqualTo(200);
        assertThat(response.header("X-Request-Id")).isEqualTo("abc-1");
        assertThat(response.body).contains("\"requestId\":\"abc-1\"", "\"pool\"", "\"sharedJvm\":false",
                "\"mode\":\"SAFE\"", "\"version\":\"" + System.getProperty("java.version") + "\"");
    }

    @Test
    void replacesUnsafeRequestId() throws IOException {
        assertThat(get("/api/system/info", "a b<c>").header("X-Request-Id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void servesDashboard() throws IOException {
        assertThat(get("/", "abc-1").body).contains("jvm-chaos-lab");
        assertThat(get("/app.js", "abc-1").status).isEqualTo(200);
        assertThat(get("/style.css", "abc-1").status).isEqualTo(200);
    }

    private Http get(String path, String requestId) throws IOException {
        return Http.call("GET", environment.getRequiredProperty("local.server.port", Integer.class), path,
                "X-Request-Id", requestId);
    }
}
