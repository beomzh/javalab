package com.example.chaoslab;

import com.example.chaoslab.guard.OutboundGuard;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.JobRegistry;
import com.example.chaoslab.util.JsonCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 연결 점검과 호출을 실제 HTTP로 확인한다. 외부 DB는 scripts/verify-db.sh에서 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "chaos.token=" + ConnectionAndCallTest.TOKEN, "chaos.control.port=0", "server.address=0.0.0.0",
        "chaos.home=${java.io.tmpdir}/chaos-lab-test-2", "chaos.outbound.pool-size=2", "chaos.limits.call-seconds=3",
        "chaos.outbound.allowed-hosts=nowhere.invalid"})
@Timeout(60)
class ConnectionAndCallTest {

    static final String TOKEN = "test-token-0123456789";

    @Autowired
    Environment environment;
    @Autowired
    JobRegistry jobs;
    @Autowired
    JsonCodec json;
    @Autowired
    OutboundGuard outbound;

    @AfterEach
    void stop() {
        jobs.stop(jobs.running());
    }

    @Test
    void probesPrimaryDatabase() throws IOException {
        Map<String, Object> result = data(api("POST", "/api/conn/targets/primary/test?count=3", null));
        assertThat(result).containsEntry("ok", true);
        assertThat(stages(result)).containsExactly("BORROW:true", "QUERY:true");
        assertThat(map(result.get("repeat"))).containsEntry("succeeded", 3);
    }

    @Test
    void reportsWhereConnectionFails() throws IOException {
        // 이 앱의 포트에 Redis 점검을 하면 접속은 되고 프로토콜 단계에서 실패한다
        add("{'id':'wrong','type':'REDIS','host':'127.0.0.1','port':" + port() + "}");
        Map<String, Object> wrong = data(api("POST", "/api/conn/targets/wrong/test", null));
        assertThat(stages(wrong)).containsExactly("DNS:true", "TCP:true", "PING:false");
        assertThat(wrong).containsEntry("failedStage", "PING").containsEntry("errorType", "PROTOCOL_ERROR");

        add("{'id':'dns','type':'TCP','host':'nowhere.invalid','port':80}");
        assertThat(data(api("POST", "/api/conn/targets/dns/test", null))).containsEntry("errorType", "DNS_FAILED");

        add("{'id':'web','type':'HTTP','url':'" + self("/index.html") + "'}");
        assertThat(data(api("POST", "/api/conn/targets/web/test", null))).containsEntry("ok", true);
        add("{'id':'web401','type':'HTTP','url':'" + self("/api/jobs") + "'}");
        assertThat(data(api("POST", "/api/conn/targets/web401/test", null)))
                .containsEntry("errorType", "UNEXPECTED_STATUS");

        assertThat(api("POST", "/api/conn/test-all", null).body).contains("\"target\":\"primary\"", "\"target\":\"dns\"");
        for (String id : Arrays.asList("wrong", "dns", "web", "web401")) {
            assertThat(api("DELETE", "/api/conn/targets/" + id, null).status).isEqualTo(200);
        }
    }

    @Test
    void refusesUnsafeTargets() throws IOException {
        assertThat(addCode("{'id':'a','type':'TCP','host':'169.254.169.254','port':80}")).contains("TARGET_NOT_ALLOWED");
        assertThat(addCode("{'id':'a','type':'TCP','host':'127.0.0.1','port':1}")).contains("TARGET_NOT_ALLOWED");
        assertThat(addCode("{'id':'a','type':'JDBC','jndiName':'java:comp/env/jdbc/x'}")).contains("BAD_REQUEST");
        assertThat(addCode("{'id':'a','type':'JDBC','vendor':'mysql','host':'nowhere.invalid','port':3306,"
                + "'database':'x?allowLoadLocalInfile=true'}")).contains("BAD_REQUEST");
        assertThat(addCode("{'id':'a','type':'NOPE'}")).contains("BAD_REQUEST");
        assertThat(addCode("{'id':'a','type':'HTTP','url':'file:///etc/passwd'}")).contains("BAD_REQUEST");
        assertThat(send("{'url':'http://10.9.9.9/'}").body).contains("TARGET_NOT_ALLOWED");
        assertThat(send("{'url':'" + self("/") + "','headers':{'Host':'x'}}").body).contains("BAD_REQUEST");
    }

    @Test
    void hidesPasswords() throws IOException {
        add("{'id':'pw','type':'REDIS','host':'nowhere.invalid','port':6379,'password':'top-secret-value'}");
        String list = api("GET", "/api/conn/targets", null).body;
        assertThat(list).contains("\"passwordSet\":true").doesNotContain("top-secret-value");
        api("DELETE", "/api/conn/targets/pw", null);
    }

    @Test
    void repliesInSequenceAndRetrySucceeds() throws IOException {
        assertThat(Http.send("POST", port(), "/hook/unknown", "x").status).isEqualTo(404);
        rule("retry", "{'sequence':[{'status':503,'times':2},{'status':200,'body':'done'}]}");

        Map<String, Object> result = data(send("{'method':'POST','url':'" + self("/hook/retry/pay?key=query-value")
                + "','body':'{}','retry':3,'retryDelayMs':1,'headers':{'Authorization':'Bearer hidden-value'}}"));

        assertThat(result).containsEntry("status", 200).containsEntry("body", "done").containsEntry("ok", true);
        assertThat((List<?>) result.get("attempts")).hasSize(3);
        assertThat(String.valueOf(result.get("url"))).doesNotContain("query-value");
        String received = api("GET", "/api/hook/retry/requests", null).body;
        assertThat(received).contains("/hook/retry/pay", String.valueOf(result.get("requestId")))
                .doesNotContain("hidden-value");
        assertThat(api("GET", "/api/call/history", null).body).doesNotContain("hidden-value", "query-value");
    }

    @Test
    void replaysAndCallsBack() throws Exception {
        rule("sink", "{'sequence':[]}");
        add("{'id':'sink','type':'HTTP','url':'" + self("/hook/sink") + "'}");
        rule("source", "{'sequence':[{'status':503},{'status':202}],'callback':{'targetId':'sink','afterMs':10}}");
        assertThat(Http.send("POST", port(), "/hook/source/1", "hello").status).isEqualTo(503);
        assertThat(Http.send("POST", port(), "/hook/source/1", "hello").status).isEqualTo(202);
        await("/api/hook/sink/requests", "receivedId");
        // 거절한 첫 요청에는 콜백이 가지 않는다
        assertThat(api("GET", "/api/hook", null).body).contains("\"channel\":\"sink\",\"total\":1");

        List<?> requests = (List<?>) json(api("GET", "/api/hook/source/requests", null)).get("data");
        String id = String.valueOf(map(requests.get(0)).get("id"));
        assertThat(data(api("POST", "/api/hook/source/replay/" + id + "?targetId=sink", null)))
                .containsEntry("status", 200);
        assertThat(api("GET", "/api/hook/sink/requests", null).body).contains("hello");
        api("DELETE", "/api/conn/targets/sink", null);
    }

    @Test
    void callbackToItselfDoesNotLoop() throws Exception {
        rule("loop", "{'sequence':[]}");
        add("{'id':'loop','type':'HTTP','url':'" + self("/hook/loop") + "'}");
        rule("loop", "{'sequence':[],'callback':{'targetId':'loop','afterMs':0}}");
        Http.send("POST", port(), "/hook/loop", "x");
        await("/api/hook/loop/requests", "receivedId");
        Thread.sleep(500);
        assertThat(api("GET", "/api/hook", null).body).contains("\"channel\":\"loop\",\"total\":2");
        api("DELETE", "/api/conn/targets/loop", null);
    }

    @Test
    void classifiesBrokenServers() throws IOException {
        assertThat(fault("HANG", 300)).isEqualTo("READ_TIMEOUT");
        assertThat(fault("RESET", 2000)).isEqualTo("RESET");
        assertThat(fault("TRUNCATE", 2000)).isEqualTo("INCOMPLETE_RESPONSE");
        assertThat(fault("GARBAGE", 1000)).isIn("PROTOCOL_ERROR", "RESET", "INCOMPLETE_RESPONSE");
        // 데이터가 계속 오면 읽기 제한에는 걸리지 않고 전체 제한에 걸린다
        assertThat(fault("DRIP", 2000)).isEqualTo("TOTAL_TIMEOUT");
    }

    private String fault(String mode, int readTimeout) throws IOException {
        Http started = api("POST", "/api/call/fault-server?minutes=1&mode=" + mode, null);
        assertThat(started.status).as(started.body).isEqualTo(200);
        Object port = map(data(started).get("params")).get("port");
        try {
            return String.valueOf(data(send("{'url':'http://127.0.0.1:" + port + "/','readTimeoutMs':" + readTimeout
                    + "}")).get("errorType"));
        } finally {
            jobs.stop(jobs.running());
        }
    }

    @Test
    void stoppedFaultServerClosesItsPort() throws IOException {
        Http started = api("POST", "/api/call/fault-server?minutes=1&mode=HANG", null);
        int port = ((Number) map(data(started).get("params")).get("port")).intValue();
        jobs.stop(jobs.running());
        // 멈춘 뒤에는 자기 포트가 아니므로 호출도 막힌다
        assertThat(send("{'url':'http://127.0.0.1:" + port + "/'}").body).contains("TARGET_NOT_ALLOWED");
        try (ServerSocket reopened = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))) {
            assertThat(reopened.isBound()).isTrue();
        }
    }

    @Test
    void redirectCannotLeaveAllowedHosts() throws IOException {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            outbound.registerSelf(server.getLocalPort());
            Thread redirect = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.getInputStream().read(new byte[4096]);
                    socket.getOutputStream().write(("HTTP/1.1 302 Found\r\nLocation: http://169.254.169.254/latest\r\n"
                            + "Content-Length: 0\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
                } catch (IOException e) {
                    // 아래 검증에서 드러난다
                }
            });
            redirect.start();
            Map<String, Object> result = data(send("{'url':'http://127.0.0.1:" + server.getLocalPort()
                    + "/','followRedirects':true}"));
            assertThat(result).containsEntry("status", 302).containsEntry("redirects", 1)
                    .containsEntry("errorType", "NOT_ALLOWED");
            outbound.unregisterSelf(server.getLocalPort());
        }
        assertThat(api("POST", "/api/call/relay", "{\"hops\":[\"http://10.9.9.9\"]}").body)
                .contains("TARGET_NOT_ALLOWED");
    }

    @Test
    void burstCountsEveryCall() throws Exception {
        rule("burst", "{'sequence':[{'status':200,'times':1000}]}");
        Http started = api("POST", "/api/call/burst", ("{'request':{'url':'" + self("/hook/burst")
                + "'},'count':40,'concurrency':4}").replace('\'', '"'));
        assertThat(started.status).as(started.body).isEqualTo(200);
        String id = String.valueOf(data(started).get("id"));
        for (int i = 0; i < 100 && !jobs.running().isEmpty(); i++) {
            Thread.sleep(100);
        }
        Job job = jobs.list().stream().filter(item -> item.getId().equals(id)).findFirst().get();
        assertThat(job.getState()).isEqualTo(Job.State.COMPLETED);
        assertThat(String.valueOf(job.snapshot())).contains("done=40", "outcomes={200=40}");
        assertThat(api("POST", "/api/call/burst", ("{'request':{'url':'" + self("/") + "'},'count':1,'concurrency':51}")
                .replace('\'', '"')).body).contains("LIMIT_EXCEEDED");
    }

    @Test
    void relayKeepsRequestIdAndStopsAtLimit() throws IOException {
        String self = "\"http://127.0.0.1:" + port() + "\"";
        String trace = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
        Http relayed = Http.send("POST", port(), "/api/call/relay",
                "{\"hops\":[" + self + "," + self + "],\"forwardToken\":true}", "Content-Type", "application/json",
                "X-Chaos-Token", TOKEN, "X-Chaos-Client", "t", "X-Request-Id", "trace-me-123", "traceparent", trace);
        // 세 단계 모두 결과와 응답 봉투에 같은 ID가 한 번씩 들어간다
        assertThat(relayed.body.split("trace-me-123", -1)).hasSize(7);
        assertThat(relayed.body.split(trace, -1)).hasSize(4);
        assertThat(relayed.body).doesNotContain(TOKEN);
        assertThat(api("POST", "/api/call/relay", "{\"hops\":[" + self + "," + self + "," + self + "," + self + ","
                + self + "," + self + "]}").body).contains("LIMIT_EXCEEDED");
    }

    @Test
    void echoReturnsWhatArrived() throws IOException {
        Http echo = api("POST", "/api/web/echo?a=1", "{\"x\":1}");
        assertThat(echo.body).contains("\"query\":\"a=1\"", "\\\"x\\\":1").doesNotContain(TOKEN);
    }

    private void await(String path, String text) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (api("GET", path, null).body.contains(text)) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError(text + "가 오지 않았습니다");
    }

    private void rule(String channel, String rule) throws IOException {
        Http response = api("PUT", "/api/hook/" + channel + "/rule", rule.replace('\'', '"'));
        assertThat(response.status).as(response.body).isEqualTo(200);
    }

    private void add(String target) throws IOException {
        Http response = api("POST", "/api/conn/targets", target.replace('\'', '"'));
        assertThat(response.status).as(response.body).isEqualTo(200);
    }

    private String addCode(String target) throws IOException {
        return api("POST", "/api/conn/targets", target.replace('\'', '"')).body;
    }

    private Http send(String request) throws IOException {
        return api("POST", "/api/call/send", request.replace('\'', '"'));
    }

    private Http api(String method, String path, String body) throws IOException {
        return Http.send(method, port(), path, body, "Content-Type", "application/json",
                "X-Chaos-Token", TOKEN, "X-Chaos-Client", "test");
    }

    private String self(String path) {
        return "http://127.0.0.1:" + port() + path;
    }

    private int port() {
        return environment.getRequiredProperty("local.server.port", Integer.class);
    }

    private Map<String, Object> json(Http response) {
        return map(json.read(response.body));
    }

    private Map<String, Object> data(Http response) {
        assertThat(response.status).as(response.body).isEqualTo(200);
        return map(json(response).get("data"));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return (Map<String, Object>) value;
    }

    private static List<String> stages(Map<String, Object> result) {
        List<String> names = new ArrayList<>();
        for (Object stage : (List<?>) result.get("stages")) {
            names.add(map(stage).get("name") + ":" + map(stage).get("ok"));
        }
        return names;
    }
}
