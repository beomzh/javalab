package com.example.chaoslab.call;

import com.example.chaoslab.guard.AccessPolicy;
import com.example.chaoslab.guard.AuditLog;
import com.example.chaoslab.guard.Caller;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.OutboundGuard;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.env.RuntimeEnvironment;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import com.example.chaoslab.util.JsonCodec;
import com.example.chaoslab.util.Stats;
import org.slf4j.MDC;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 호출을 보내고 결과를 남긴다. */
@Service
public class CallService {

    static final String HOP_HEADER = "X-Chaos-Hop";
    private static final int MAX_HOPS = 5;
    private static final int HISTORY = 200;

    private final CallClient client;
    private final OutboundGuard guard;
    private final AuditLog audit;
    private final ScenarioRunner runner;
    private final Limits limits;
    private final JsonCodec json;
    private final int workers;
    private final Deque<Map<String, Object>> history = new ArrayDeque<>();

    public CallService(CallClient client, OutboundGuard guard, AuditLog audit, ScenarioRunner runner, Limits limits,
                       JsonCodec json, Environment environment, RuntimeEnvironment runtime) {
        this.client = client;
        this.guard = guard;
        this.audit = audit;
        this.runner = runner;
        this.limits = limits;
        this.json = json;
        // 외장 WAS의 워커 수는 알 수 없으므로 작게 가정한다
        this.workers = runtime.isExternalWas() ? 20
                : environment.getProperty("server.tomcat.threads.max", Integer.class, 200);
    }

    public CallResult send(CallRequest request) {
        URI uri = client.validate(request);
        audit.requireRecord("CALL", Caller.current(), null, null, request.method + " " + CallClient.withoutQuery(uri));
        return keep(client.execute(request));
    }

    /** 사람이 누르지 않은 호출(콜백 등)도 이력에 남긴다. */
    CallResult sendAs(Caller caller, CallRequest request, String requestId) {
        URI uri = client.validate(request);
        audit.requireRecord("CALL", caller, null, null, request.method + " " + CallClient.withoutQuery(uri));
        return keep(client.execute(request, requestId, null));
    }

    private CallResult keep(CallResult result) {
        synchronized (history) {
            history.addFirst(result.snapshot());
            if (history.size() > HISTORY) {
                history.removeLast();
            }
        }
        return result;
    }

    public List<Map<String, Object>> history() {
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }

    public Job burst(CallRequest request, int count, int concurrency) {
        URI uri = client.validate(request);
        Limits.require("count", count, limits.get(Limits.Key.CALL_COUNT));
        int max = limits.get(Limits.Key.CALL_CONCURRENCY);
        if (guard.isSelf(uri.getHost(), CallClient.port(uri))) {
            // 자기 자신을 부르면 요청과 응답 양쪽에서 워커를 쓴다
            max = Math.max(1, Math.min(max, workers / 2));
        }
        Limits.require("concurrency", concurrency, max);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("url", request.method + " " + CallClient.withoutQuery(uri));
        params.put("count", count);
        params.put("concurrency", concurrency);
        String requestId = String.valueOf(MDC.get("requestId"));
        String trace = MDC.get("traceparent");
        long ttl = limits.get(Limits.Key.JOB_MINUTES) * 60L;
        return runner.start(Scenario.CALL_BURST, params, ttl,
                job -> run(job, request, count, concurrency, requestId, trace));
    }

    private void run(Job job, CallRequest request, int count, int concurrency, String requestId, String trace)
            throws InterruptedException {
        AtomicInteger next = new AtomicInteger();
        Tally tally = new Tally(count);
        List<Thread> threads = new ArrayList<>();
        try {
            for (int i = 0; i < concurrency; i++) {
                Thread thread = new Thread(() -> {
                    for (int n; !job.isStopRequested() && (n = next.incrementAndGet()) <= count; ) {
                        tally.add(client.execute(request, requestId + "-" + n, trace));
                    }
                }, "chaos-" + job.getId() + "-" + i);
                thread.setDaemon(true);
                thread.start();
                threads.add(thread);
            }
            for (Thread thread : threads) {
                while (thread.isAlive()) {
                    thread.join(500);
                    job.setResult(tally.snapshot(client.poolSnapshot()));
                }
            }
        } finally {
            next.set(count);
            for (Thread thread : threads) {
                thread.interrupt();
            }
            for (Thread thread : threads) {
                thread.join(200);
            }
            job.setResult(tally.snapshot(client.poolSnapshot()));
        }
    }

    /** 반복 호출의 집계. */
    private static final class Tally {
        private final int requested;
        private final List<Double> millis = new ArrayList<>();
        private final Map<String, Integer> outcomes = new TreeMap<>();

        Tally(int requested) {
            this.requested = requested;
        }

        synchronized void add(CallResult result) {
            millis.add(result.totalMs());
            outcomes.merge(result.errorType() != null ? result.errorType().name() : String.valueOf(result.status()),
                    1, Integer::sum);
        }

        synchronized Map<String, Object> snapshot(Map<String, Object> pool) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("requested", requested);
            result.put("done", millis.size());
            result.put("outcomes", new TreeMap<>(outcomes));
            result.put("ms", Stats.of(millis));
            result.put("pool", pool);
            return result;
        }
    }

    /** 다음 인스턴스로 이어서 호출한다. 분산 추적이 끊기지 않는지 확인하는 용도다. */
    public Map<String, Object> relay(List<String> hops, String hopHeader, String token, boolean forwardToken) {
        int hop = hopHeader != null && hopHeader.matches("\\d{1,2}") ? Integer.parseInt(hopHeader) : 0;
        if (hop > MAX_HOPS || hop + hops.size() > MAX_HOPS) {
            throw ChaosException.limit("연쇄 호출은 " + MAX_HOPS + "번까지입니다");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("hop", hop);
        result.put("requestId", MDC.get("requestId"));
        result.put("traceparent", MDC.get("traceparent"));
        if (hops.isEmpty()) {
            return result;
        }
        Map<String, Object> rest = new LinkedHashMap<>();
        rest.put("hops", hops.subList(1, hops.size()));
        rest.put("forwardToken", forwardToken);
        CallRequest request = new CallRequest();
        request.method = "POST";
        request.url = hops.get(0).replaceAll("/+$", "") + "/api/call/relay";
        request.body = json.write(rest);
        request.readTimeoutMs = (int) Math.min(60_000, TimeUnit.SECONDS.toMillis(10L * hops.size()));
        request.headers.put(AccessPolicy.CLIENT_HEADER, "relay");
        request.headers.put(HOP_HEADER, String.valueOf(hop + 1));
        // 다른 서버에 토큰을 넘기는 일이므로 요청한 사람이 정한 경우에만 보낸다
        if (forwardToken && token != null) {
            request.headers.put(AccessPolicy.TOKEN_HEADER, token);
        }
        CallResult next = send(request);
        Map<String, Object> outcome = new LinkedHashMap<>();
        outcome.put("url", hops.get(0));
        outcome.put("status", next.status());
        outcome.put("errorType", next.errorType());
        outcome.put("ms", next.totalMs());
        try {
            outcome.put("response", next.body() == null ? null : json.read(next.body()));
        } catch (IllegalArgumentException e) {
            outcome.put("response", next.body());
        }
        result.put("next", outcome);
        return result;
    }
}
