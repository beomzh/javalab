package com.example.chaoslab.call;

import com.example.chaoslab.conn.ConnectionService;
import com.example.chaoslab.conn.Target;
import com.example.chaoslab.guard.AuditLog;
import com.example.chaoslab.guard.Caller;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.WebAccess;
import com.example.chaoslab.util.JsonCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** 외부에서 온 호출을 기록하고 정해 둔 응답을 돌려준다. */
@Service
public class HookService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(HookService.class);
    private static final String CALLBACK_HEADER = "X-Chaos-Callback";
    private static final int MAX_CHANNELS = 50;
    private static final int KEEP_REQUESTS = 100;
    private static final int BODY_LIMIT = 64 * 1024;
    private static final int READ_LIMIT = 10 * 1024 * 1024;
    private static final int MAX_PENDING_CALLBACKS = 100;

    /** 보낼 응답. */
    public static final class Reply {
        public final int status;
        public final String contentType;
        public final byte[] body;

        Reply(int status, String contentType, byte[] body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }
    }

    private static final class Received {
        String id;
        String path;
        String method;
        Map<String, String> headers;
        String body;
        Map<String, Object> view;
    }

    private static final class Channel {
        final Deque<Received> requests = new ArrayDeque<>();
        HookRule rule;
        long total;
        /** 규칙을 바꾼 뒤 받은 횟수. 어느 응답 차례인지 정한다. */
        long sinceRule;
    }

    private final Map<String, Channel> channels = new LinkedHashMap<>();
    private final CallService calls;
    private final ConnectionService connections;
    private final AuditLog audit;
    private final JsonCodec json;
    private final Limits limits;
    private final boolean exposed;
    private final Semaphore delays;
    private final ScheduledThreadPoolExecutor callbacks;

    public HookService(CallService calls, ConnectionService connections, AuditLog audit, JsonCodec json,
                       Limits limits, WebAccess access) {
        this.calls = calls;
        this.connections = connections;
        this.audit = audit;
        this.json = json;
        this.limits = limits;
        this.exposed = access.isExposed();
        this.delays = new Semaphore(limits.get(Limits.Key.CONCURRENT_DELAYS));
        this.callbacks = new ScheduledThreadPoolExecutor(2, task -> {
            Thread thread = new Thread(task, "chaos-callback");
            thread.setDaemon(true);
            return thread;
        });
    }

    public Reply receive(String name, String method, String path, String query, Map<String, String> headers,
                         String ip, InputStream in) throws IOException, InterruptedException {
        Received request = new Received();
        request.id = UUID.randomUUID().toString().substring(0, 8);
        request.method = method;
        request.path = path;
        request.headers = new LinkedHashMap<>();
        headers.forEach((key, value) -> request.headers.put(key, HeaderMask.value(key, value)));

        // 등록되지 않은 채널이면 본문을 읽기 전에 거부한다
        HookRule rule;
        long turn;
        synchronized (channels) {
            Channel channel = channel(name, !exposed);
            channel.total++;
            turn = channel.sinceRule++;
            rule = channel.rule;
        }
        long size = readBody(in, request);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", request.id);
        view.put("time", OffsetDateTime.now().toString());
        view.put("method", method);
        view.put("path", path);
        view.put("query", query);
        view.put("ip", ip);
        view.put("headers", request.headers);
        view.put("bytes", size);
        view.put("body", request.body);
        view.put("bodyTruncated", size > BODY_LIMIT);

        HookRule.Step step = rule == null ? null : pick(rule, turn);
        view.put("replied", step == null ? 200 : step.status);
        request.view = view;
        synchronized (channels) {
            Channel channel = channels.get(name);
            if (channel != null) {
                channel.requests.addFirst(request);
                if (channel.requests.size() > KEEP_REQUESTS) {
                    channel.requests.removeLast();
                }
            }
        }

        Reply reply = step == null ? accepted(name, request.id) : reply(step);
        // 콜백 대상이 다시 콜백하는 채널이면 끝없이 이어지므로 콜백으로 온 호출에는 콜백하지 않는다
        boolean fromCallback = headers.keySet().stream().anyMatch(CALLBACK_HEADER::equalsIgnoreCase);
        // 거절한 요청에는 실제 상대 시스템처럼 콜백하지 않는다
        if (rule != null && rule.callback != null && !fromCallback && reply.status < 400) {
            schedule(name, request.id, rule.callback);
        }
        return reply;
    }

    /** 헤더와 본문을 화면에 보여줄 형태로 바꾼다. */
    public Map<String, Object> describe(Map<String, String> headers, InputStream in) throws IOException {
        Received request = new Received();
        long size = readBody(in, request);
        Map<String, String> shown = new LinkedHashMap<>();
        headers.forEach((key, value) -> shown.put(key, HeaderMask.value(key, value)));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("headers", shown);
        result.put("bytes", size);
        result.put("body", request.body);
        return result;
    }

    private static long readBody(InputStream in, Received request) throws IOException {
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long size = 0;
        for (int n; size < READ_LIMIT && (n = in.read(buffer)) > 0; size += n) {
            kept.write(buffer, 0, Math.min(n, BODY_LIMIT - kept.size()));
        }
        request.body = new String(kept.toByteArray(), StandardCharsets.UTF_8);
        return size;
    }

    static HookRule.Step pick(HookRule rule, long turn) {
        if (rule.sequence.isEmpty()) {
            return null;
        }
        long left = turn;
        for (HookRule.Step step : rule.sequence) {
            if (left < step.times) {
                return step;
            }
            left -= step.times;
        }
        return rule.sequence.get(rule.sequence.size() - 1);
    }

    private Reply accepted(String channel, String id) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("received", true);
        body.put("channel", channel);
        body.put("id", id);
        return new Reply(200, "application/json", json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private Reply reply(HookRule.Step step) throws InterruptedException {
        if (step.delayMs > 0) {
            // 인증 없이 부를 수 있는 경로라 지연으로 WAS 스레드를 다 쓰지 못하게 막는다
            if (!delays.tryAcquire()) {
                return new Reply(503, "text/plain;charset=UTF-8",
                        "too many delayed responses".getBytes(StandardCharsets.UTF_8));
            }
            try {
                Thread.sleep(step.delayMs);
            } finally {
                delays.release();
            }
        }
        return new Reply(step.status, step.contentType,
                step.body == null ? new byte[0] : step.body.getBytes(StandardCharsets.UTF_8));
    }

    private void schedule(String channel, String id, HookRule.Callback callback) {
        if (callbacks.getQueue().size() >= MAX_PENDING_CALLBACKS) {
            log.warn("대기 중인 콜백이 {}개라 보내지 않습니다: {}", MAX_PENDING_CALLBACKS, channel);
            return;
        }
        callbacks.schedule(() -> {
            try {
                CallRequest request = new CallRequest();
                request.method = callback.method;
                request.url = httpTarget(callback.targetId).getUrl();
                if (callback.body != null) {
                    request.body = callback.body;
                } else {
                    Map<String, Object> body = new LinkedHashMap<>();
                    body.put("channel", channel);
                    body.put("receivedId", id);
                    request.body = json.write(body);
                }
                request.headers.put(CALLBACK_HEADER, id);
                calls.sendAs(Caller.of("callback:" + channel, "-"), request, "callback-" + id);
            } catch (RuntimeException e) {
                log.warn("콜백을 보내지 못했습니다: {} {}", channel, id, e);
            }
        }, callback.afterMs, TimeUnit.MILLISECONDS);
    }

    private Target httpTarget(String id) {
        Target target = connections.find(String.valueOf(id));
        if (target.getType() != Target.Type.HTTP) {
            throw new ChaosException(400, "BAD_REQUEST", "HTTP 대상만 쓸 수 있습니다: " + id);
        }
        return target;
    }

    /** channels를 잠근 상태에서 불러야 한다. */
    private Channel channel(String name, boolean create) {
        Channel channel = channels.get(name);
        if (channel != null) {
            return channel;
        }
        if (!name.matches("[A-Za-z0-9_-]{1,40}")) {
            throw new ChaosException(400, "BAD_REQUEST", "채널 이름은 영문, 숫자, -, _로 40자까지입니다");
        }
        if (!create) {
            throw new ChaosException(404, "CHANNEL_NOT_FOUND", "등록되지 않은 채널입니다");
        }
        if (channels.size() >= MAX_CHANNELS) {
            throw ChaosException.limit("채널은 " + MAX_CHANNELS + "개까지입니다");
        }
        channel = new Channel();
        channels.put(name, channel);
        return channel;
    }

    /** 규칙을 정하면서 채널을 만든다. 외부에 열린 환경에서는 이렇게 만든 채널만 호출을 받는다. */
    public void setRule(String name, HookRule rule) {
        if (rule.sequence == null) {
            rule.sequence = new ArrayList<>();
        }
        Limits.require("sequence 개수", rule.sequence.size(), 0, 20);
        for (HookRule.Step step : rule.sequence) {
            Limits.require("status", step.status, 200, 599);
            Limits.require("times", step.times, 1_000_000);
            Limits.require("delayMs", step.delayMs, 0, limits.get(Limits.Key.DELAY_SECONDS) * 1000);
            if (step.body != null && step.body.length() > BODY_LIMIT) {
                throw ChaosException.limit("응답 본문은 64KB까지입니다");
            }
            if (step.contentType == null || !step.contentType.matches("[\\w.+-]+/[\\w.+-]+(;\\s*charset=[\\w-]+)?")) {
                throw new ChaosException(400, "BAD_REQUEST", "contentType 형식이 맞지 않습니다");
            }
        }
        if (rule.callback != null) {
            httpTarget(rule.callback.targetId);
            Limits.require("afterMs", rule.callback.afterMs, 0, 60_000);
        }
        synchronized (channels) {
            Channel channel = channel(name, true);
            channel.rule = rule;
            channel.sinceRule = 0;
        }
        audit.record("HOOK_RULE", Caller.current(), null, null, name);
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<>();
        synchronized (channels) {
            channels.forEach((name, channel) -> {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("channel", name);
                item.put("total", channel.total);
                item.put("rule", channel.rule);
                result.add(item);
            });
        }
        return result;
    }

    public List<Map<String, Object>> requests(String name) {
        synchronized (channels) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Received request : channel(name, false).requests) {
                result.add(request.view);
            }
            return result;
        }
    }

    public CallResult replay(String name, String id, String targetId) {
        Received found = null;
        synchronized (channels) {
            for (Received request : channel(name, false).requests) {
                if (request.id.equals(id)) {
                    found = request;
                }
            }
        }
        if (found == null) {
            throw new ChaosException(404, "REQUEST_NOT_FOUND", "없는 요청입니다: " + id);
        }
        CallRequest request = new CallRequest();
        request.method = found.method;
        request.url = httpTarget(targetId).getUrl();
        request.body = found.body.isEmpty() ? null : found.body;
        found.headers.forEach((key, value) -> {
            // 가린 값은 원래 값을 모르므로 보내지 않는다
            if (key.equalsIgnoreCase("content-type") || key.toLowerCase(Locale.ROOT).startsWith("x-")
                    && !key.equalsIgnoreCase(CALLBACK_HEADER) && !HeaderMask.isSecret(key)) {
                request.headers.put(key, value);
            }
        });
        return calls.send(request);
    }

    public void remove(String name) {
        synchronized (channels) {
            channel(name, false);
            channels.remove(name);
        }
        audit.record("HOOK_REMOVE", Caller.current(), null, null, name);
    }

    @Override
    public void destroy() throws InterruptedException {
        callbacks.shutdownNow();
        callbacks.awaitTermination(3, TimeUnit.SECONDS);
    }
}
