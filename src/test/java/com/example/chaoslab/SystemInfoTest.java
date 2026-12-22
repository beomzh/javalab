package com.example.chaoslab;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import static org.assertj.core.api.Assertions.assertThat;

/** 닿을 수 없는 DB를 지정해 DB가 꺼져 있어도 앱이 뜨는지 함께 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/none")
class SystemInfoTest {

    @Autowired
    Environment environment;

    @Test
    void returnsInfoWithoutDatabase() throws IOException {
        HttpURLConnection connection = get("/api/system/info", "abc-1");

        assertThat(connection.getResponseCode()).isEqualTo(200);
        assertThat(connection.getHeaderField("X-Request-Id")).isEqualTo("abc-1");
        assertThat(body(connection)).contains("\"requestId\":\"abc-1\"", "\"pool\"", "\"sharedJvm\":false",
                "\"version\":\"" + System.getProperty("java.version") + "\"");
    }

    @Test
    void replacesUnsafeRequestId() throws IOException {
        assertThat(get("/api/system/info", "a b<c>").getHeaderField("X-Request-Id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void servesDashboard() throws IOException {
        assertThat(body(get("/", "abc-1"))).contains("jvm-chaos-lab");
    }

    private HttpURLConnection get(String path, String requestId) throws IOException {
        String port = environment.getRequiredProperty("local.server.port");
        HttpURLConnection connection = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        connection.setRequestProperty("X-Request-Id", requestId);
        return connection;
    }

    private static String body(HttpURLConnection connection) throws IOException {
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        }
    }
}
