package com.example.javalab;

import com.example.javalab.guard.WebAccess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    void callButtonCreatesSessionAndCountsIt() throws IOException {
        Http first = session("POST", "/call", null, null);
        String cookie = first.header("Set-Cookie").split(";")[0];
        assertThat(first.body).contains("\"state\":\"NONE\"", "\"reads\":1", "\"serverIp\":\"127.0.0.1\"",
                "\"clientIp\":\"127.0.0.1\"");
        assertThat(session("POST", "/call", cookie, null).body).contains("\"state\":\"KEPT\"", "\"reads\":2");
        // 화면이 상태만 볼 때는 횟수가 오르지 않는다
        assertThat(session("GET", "?count=false", cookie, null).body).contains("\"state\":\"KEPT\"", "\"reads\":2");

        int before = activeSessions();
        assertThat(before).isPositive();
        session("DELETE", cookie, null);
        assertThat(activeSessions()).isEqualTo(before - 1);
        assertThat(session("POST", "/call", cookie, null).body).contains("\"state\":\"LOST\"", "\"reads\":1");
        assertThat(activeSessions()).isEqualTo(before);
    }

    @Test
    void refusesHighRiskInSafeMode() throws IOException {
        for (String path : new String[]{"/api/jvm/heap/exhaust?maxMb=1", "/api/jvm/heap/leak?maxMb=1",
                "/api/jvm/metaspace?maxClasses=1", "/api/jvm/direct?maxMb=1", "/api/thread/starve?count=1&seconds=1",
                "/api/thread/create?count=1", "/api/thread/deadlock", "/api/io/disk/fill?sizeMb=1"}) {
            Http refused = Http.call("POST", environment.getRequiredProperty("local.server.port", Integer.class), path,
                    "X-Chaos-Client", "test");
            assertThat(refused.body).as(path).contains("CHAOS_DISABLED");
        }
    }

    @Test
    void showsServerUsage() throws IOException {
        assertThat(get("/api/system/info", "abc-1").body)
                .contains("\"addresses\":[", "\"processCpu\":", "\"systemCpu\":", "\"memoryTotal\":", "\"uptimeSeconds\":");
    }

    @Test
    void replacesUnsafeRequestId() throws IOException {
        assertThat(get("/api/system/info", "a b<c>").header("X-Request-Id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void servesDashboard() throws IOException {
        assertThat(get("/", "abc-1").body).contains("javalab");
        // 접근 검사에서 빠뜨린 화면 파일이 있으면 그 화면이 통째로 멈춘다.
        Matcher file = Pattern.compile("(?:src|href)=\"([\\w.]+)\"").matcher(get("/", "abc-1").body);
        int files = 0;
        for (; file.find(); files++) {
            assertThat(WebAccess.isPublic("/" + file.group(1))).as(file.group(1)).isTrue();
            assertThat(get("/" + file.group(1), "abc-1").status).as(file.group(1)).isEqualTo(200);
        }
        assertThat(files).isEqualTo(6);
    }

    private int activeSessions() throws IOException {
        Matcher active = Pattern.compile("\"active\":(\\d+),\"recent\"").matcher(get("/api/system/info", "abc-1").body);
        assertThat(active.find()).isTrue();
        return Integer.parseInt(active.group(1));
    }

    private Http session(String method, String cookie, String body) throws IOException {
        return session(method, "", cookie, body);
    }

    private Http session(String method, String path, String cookie, String body) throws IOException {
        String[] headers = cookie == null
                ? new String[]{"X-Chaos-Client", "test", "Content-Type", "application/json"}
                : new String[]{"X-Chaos-Client", "test", "Content-Type", "application/json", "Cookie", cookie};
        return Http.send(method, environment.getRequiredProperty("local.server.port", Integer.class),
                "/api/web/session" + path, body, headers);
    }

    private Http get(String path, String requestId) throws IOException {
        return Http.call("GET", environment.getRequiredProperty("local.server.port", Integer.class), path,
                "X-Request-Id", requestId);
    }
}
