package com.example.javalab.job;

import com.example.javalab.guard.AccessPolicy;
import com.example.javalab.guard.Caller;
import com.example.javalab.guard.ChaosException;
import com.example.javalab.guard.ChaosProperties;
import com.example.javalab.guard.Limits;
import com.example.javalab.guard.Preflight;
import com.example.javalab.util.JsonCodec;
import com.example.javalab.util.WorkerThreads;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * WAS와 별개인 제어 포트. WAS 스레드가 모두 막혀도 여기서 멈출 수 있다.
 * 포트를 열지 못해도 앱은 계속 뜬다.
 */
@Component
public class ControlServer implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ControlServer.class);

    private final ScenarioRunner runner;
    private final JobRegistry jobs;
    private final JsonCodec json;
    private final AccessPolicy policy;
    private final ExecutorService executor;
    private final WorkerThreads workers = new WorkerThreads("chaos-control");
    private final Preflight preflight;
    private final String address;
    private volatile HttpServer server;
    private volatile String problem;
    private boolean closed;

    public ControlServer(ChaosProperties properties, ScenarioRunner runner, JobRegistry jobs,
                         JsonCodec json, Preflight preflight) {
        this.runner = runner;
        this.jobs = jobs;
        this.json = json;
        this.preflight = preflight;
        this.address = properties.getControl().getAddress();
        this.policy = new AccessPolicy(AccessPolicy.isExposed(address));

        ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), workers);
        // 스레드를 더 만들 수 없는 상황에서도 중지할 수 있게 미리 만들어 둔다
        pool.prestartAllCoreThreads();
        this.executor = pool;
        try {
            listen(properties.getControl().getPort());
        } catch (IOException | RuntimeException e) {
            problem = failure(properties.getControl().getPort(), e);
            log.warn("{}. WAS 스레드가 막히면 중지할 수 없습니다", problem);
        }
    }

    /** 실행 중에 제어 포트를 정하거나 바꾼다. 새 포트를 열지 못하면 쓰던 포트를 그대로 둔다. */
    public synchronized void open(int port) {
        Limits.require("controlPort", port, 65_535);
        if (closed) {
            throw new ChaosException(503, "SHUTTING_DOWN", "앱이 종료되는 중입니다");
        }
        if (port == port()) {
            return;
        }
        try {
            listen(port);
        } catch (IOException | RuntimeException e) {
            log.warn("제어 포트를 {}로 바꾸지 못했습니다", port, e);
            throw new ChaosException(409, "CONTROL_PORT_FAILED", failure(port, e) + ". 비어 있는 다른 포트를 쓰세요");
        }
    }

    private void listen(int port) throws IOException {
        HttpServer created = HttpServer.create(new InetSocketAddress(address, port), 0);
        created.setExecutor(executor);
        created.createContext("/", this::handle);
        created.start();
        HttpServer previous = server;
        server = created;
        problem = null;
        preflight.setControlAvailable(true);
        log.info("제어 포트: http://{}:{}", address, port());
        if (previous != null) {
            previous.stop(0);
        }
    }

    private String failure(int port, Exception cause) {
        return "제어 포트 " + address + ":" + port + "를 열지 못했습니다: " + cause.getMessage();
    }

    public int port() {
        HttpServer current = server;
        return current == null ? -1 : current.getAddress().getPort();
    }

    public Map<String, Object> snapshot() {
        int port = port();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("available", port > 0);
        result.put("port", port > 0 ? port : null);
        result.put("problem", problem);
        return result;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String route = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
        try {
            if ("GET /".equals(route)) {
                send(exchange, 200, "text/html; charset=utf-8", page());
                return;
            }
            policy.check(exchange.getRequestMethod(), exchange.getRequestHeaders()::getFirst);
            Caller.set(Caller.of(exchange.getRequestHeaders().getFirst(Caller.HEADER),
                    exchange.getRemoteAddress().getAddress().getHostAddress()));
            if ("GET /status".equals(route)) {
                sendJson(exchange, 200, status());
            } else if ("POST /stop-all".equals(route)) {
                sendJson(exchange, 200, success(runner.stopAll("제어 포트")));
            } else {
                throw new ChaosException(404, "NOT_FOUND", "없는 경로입니다");
            }
        } catch (ChaosException e) {
            sendJson(exchange, e.getStatus(), failure(e.getCode(), e.getMessage()));
        } catch (RuntimeException e) {
            log.error("제어 요청 처리 실패: {}", route, e);
            sendJson(exchange, 500, failure("INTERNAL_ERROR", "처리하지 못했습니다. 서버 로그를 확인하세요"));
        } finally {
            Caller.set(null);
            exchange.close();
        }
    }

    private Map<String, Object> status() {
        List<Object> running = new ArrayList<>();
        for (Job job : jobs.running()) {
            running.add(job.snapshot());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("running", running);
        return success(data);
    }

    private static Map<String, Object> success(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        return body;
    }

    private static Map<String, Object> failure(String code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("error", error);
        return body;
    }

    private void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("Content-Security-Policy", "frame-ancestors 'none'");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    private static byte[] page() throws IOException {
        try (InputStream in = ControlServer.class.getResourceAsStream("/control.html")) {
            if (in == null) {
                throw new IOException("control.html이 없습니다");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        }
    }

    @Override
    public synchronized void destroy() {
        closed = true;
        if (server != null) {
            server.stop(0);
        }
        workers.stop(executor);
    }
}
