package com.example.javalab;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** 닿을 수 없는 DB를 지정해 DB가 꺼져 있어도 앱이 뜨는지 함께 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:postgresql://127.0.0.1:1/none",
        "chaos.control.port=0", "chaos.instance-name=WAS1", "chaos.home=${java.io.tmpdir}/javalab-test"})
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
    void showsInstanceName() throws IOException {
        Http response = get("/api/system/info", "abc-1");

        assertThat(response.body).contains("\"instance\":\"WAS1\"");
        assertThat(response.header("X-Chaos-Instance")).isEqualTo("WAS1");
        assertThat(get("/", "abc-1").header("X-Chaos-Instance")).isEqualTo("WAS1");
    }

    @Test
    void tellsWhetherSessionIsKept() throws IOException {
        assertThat(session("GET", null, null).body).contains("\"state\":\"NONE\"", "\"sessionId\":null");

        Http saved = session("POST", null, "{\"value\":\"cart-3\"}");
        String cookie = saved.header("Set-Cookie").split(";")[0];
        assertThat(session("GET", cookie, null).body)
                .contains("\"state\":\"KEPT\"", "\"value\":\"cart-3\"", "\"savedBy\":\"WAS1\"", "\"reads\":1");

        // 다른 서버가 만든 세션처럼 모르는 ID가 오면 새 세션을 만들지 않고 알린다
        Http lost = session("GET", "JSESSIONID=0123456789ABCDEF", null);
        assertThat(lost.body).contains("\"state\":\"LOST\"", "\"requestedSessionId\":\"0123456789ABCDEF\"");
        assertThat(lost.header("Set-Cookie")).isNull();

        session("DELETE", cookie, null);
        assertThat(session("GET", cookie, null).body).contains("\"state\":\"LOST\"");
    }

    @Test
    void replacesUnsafeRequestId() throws IOException {
        assertThat(get("/api/system/info", "a b<c>").header("X-Request-Id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void servesDashboard() throws IOException {
        assertThat(get("/", "abc-1").body).contains("javalab");
        assertThat(get("/app.js", "abc-1").status).isEqualTo(200);
        assertThat(get("/style.css", "abc-1").status).isEqualTo(200);
    }

    private Http session(String method, String cookie, String body) throws IOException {
        String[] headers = cookie == null
                ? new String[]{"X-Chaos-Client", "test", "Content-Type", "application/json"}
                : new String[]{"X-Chaos-Client", "test", "Content-Type", "application/json", "Cookie", cookie};
        return Http.send(method, environment.getRequiredProperty("local.server.port", Integer.class),
                "/api/web/session", body, headers);
    }

    private Http get(String path, String requestId) throws IOException {
        return Http.call("GET", environment.getRequiredProperty("local.server.port", Integer.class), path,
                "X-Request-Id", requestId);
    }
}
