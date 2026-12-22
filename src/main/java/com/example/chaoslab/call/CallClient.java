package com.example.chaoslab.call;

import com.example.chaoslab.conn.ErrorType;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.ChaosProperties;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.OutboundGuard;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.apache.hc.core5.pool.PoolStats;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 외부로 나가는 HTTP 호출. 재시도와 리다이렉트를 직접 처리해 무슨 일이 있었는지 숨기지 않는다. */
@Component
public class CallClient implements DisposableBean {

    static final int BODY_LIMIT = 64 * 1024;
    private static final int REQUEST_LIMIT = 1024 * 1024;
    private static final long READ_LIMIT = 100L * 1024 * 1024;
    private static final int MAX_REDIRECTS = 5;
    private static final Set<String> METHODS = new HashSet<>(Arrays.asList(
            "GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    /** 클라이언트가 정해야 하는 헤더. 바꾸면 요청의 경계나 대상이 달라질 수 있다. */
    private static final Set<String> RESERVED = new HashSet<>(Arrays.asList(
            "host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "trailer"));

    private final OutboundGuard guard;
    private final Limits limits;
    private final PoolingHttpClientConnectionManager pool;
    private final CloseableHttpClient client;
    private final ScheduledThreadPoolExecutor watchdog;

    public CallClient(OutboundGuard guard, Limits limits, ChaosProperties properties) {
        this.guard = guard;
        this.limits = limits;
        int size = properties.getOutbound().getPoolSize();
        this.pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(size)
                .setMaxConnPerRoute(size)
                .setDnsResolver(new GuardedResolver())
                .build();
        this.client = HttpClients.custom()
                .setConnectionManager(pool)
                .disableAutomaticRetries()
                .disableRedirectHandling()
                .disableCookieManagement()
                .disableAuthCaching()
                .disableContentCompression()
                .setUserAgent("jvm-chaos-lab")
                .build();
        this.watchdog = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "chaos-call-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        watchdog.setRemoveOnCancelPolicy(true);
    }

    /** 접속할 IP를 고르는 순간에 다시 검사한다. 포트는 요청마다 따로 확인한다. */
    private final class GuardedResolver implements DnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            Integer port = CURRENT_PORT.get();
            return guard.resolve(host, port == null ? 0 : port);
        }

        @Override
        public String resolveCanonicalHostname(String host) {
            return host;
        }
    }

    private static final ThreadLocal<Integer> CURRENT_PORT = new ThreadLocal<>();

    /** 잘못된 요청이면 보내기 전에 거부한다. */
    public URI validate(CallRequest request) {
        URI uri = parse(request.url);
        if (request.method == null || !METHODS.contains(request.method.toUpperCase(Locale.ROOT))) {
            throw bad("지원하지 않는 메서드입니다: " + request.method);
        }
        Limits.require("connectTimeoutMs", request.connectTimeoutMs, 60_000);
        Limits.require("readTimeoutMs", request.readTimeoutMs, 60_000);
        Limits.require("retry", request.retry, 0, 5);
        Limits.require("retryDelayMs", request.retryDelayMs, 0, 10_000);
        if (request.body != null && request.body.length() > REQUEST_LIMIT) {
            throw ChaosException.limit("본문은 1MB까지 보낼 수 있습니다");
        }
        if (request.headers != null) {
            request.headers.forEach((name, value) -> {
                if (!name.matches("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,100}") || value == null
                        || value.matches("(?s).*[\\x00-\\x08\\x0a-\\x1f\\x7f].*")) {
                    throw bad("헤더 형식이 맞지 않습니다: " + name);
                }
                if (RESERVED.contains(name.toLowerCase(Locale.ROOT))) {
                    throw bad(name + " 헤더는 직접 지정할 수 없습니다");
                }
            });
        }
        checkAllowed(uri);
        return uri;
    }

    private static URI parse(String url) {
        try {
            URI uri = URI.create(String.valueOf(url));
            if (uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
                return uri;
            }
        } catch (IllegalArgumentException e) {
            // 아래에서 같은 이유로 거부한다
        }
        throw bad("url은 http:// 또는 https://로 시작하고 계정 정보가 없어야 합니다");
    }

    private static ChaosException bad(String message) {
        return new ChaosException(400, "BAD_REQUEST", message);
    }

    static int port(URI uri) {
        return uri.getPort() > 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private void checkAllowed(URI uri) {
        try {
            guard.resolve(uri.getHost(), port(uri));
        } catch (UnknownHostException e) {
            // 이름을 못 찾는 것은 호출 결과로 보여준다
        }
    }

    public CallResult execute(CallRequest request) {
        String id = MDC.get("requestId");
        return execute(request, id == null ? UUID.randomUUID().toString() : id, MDC.get("traceparent"));
    }

    /** 실패도 결과로 돌려준다. 예외는 요청 자체가 잘못됐을 때만 난다. */
    CallResult execute(CallRequest request, String requestId, String trace) {
        URI uri = validate(request);
        CallResult result = new CallResult(request.method.toUpperCase(Locale.ROOT), withoutQuery(uri), requestId);
        long start = System.nanoTime();
        long deadline = start + TimeUnit.SECONDS.toNanos(limits.get(Limits.Key.CALL_SECONDS));
        for (int attempt = 0; attempt <= request.retry; attempt++) {
            result.clear();
            long began = System.nanoTime();
            attempt(request, uri, requestId, trace, result, deadline);
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("status", result.status == 0 ? null : result.status);
            summary.put("errorType", result.errorType);
            summary.put("ms", millis(began));
            result.attempts.add(summary);
            boolean retryable = result.error != null && !(result.error instanceof ChaosException)
                    || result.status == 502 || result.status == 503 || result.status == 504;
            long wait = TimeUnit.MILLISECONDS.toNanos(request.retryDelayMs);
            if (!retryable || attempt == request.retry || System.nanoTime() + wait >= deadline) {
                break;
            }
            try {
                TimeUnit.NANOSECONDS.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        result.totalMs = millis(start);
        return result;
    }

    private void attempt(CallRequest request, URI first, String requestId, String trace, CallResult result,
                         long deadline) {
        URI uri = first;
        String method = result.method;
        boolean sendBody = request.body != null;
        long start = System.nanoTime();
        try {
            while (true) {
                HttpUriRequestBase message = message(request, uri, method, sendBody, sameOrigin(first, uri), requestId, trace);
                URI next = exchange(message, uri, result, start, deadline);
                if (next == null || !request.followRedirects) {
                    return;
                }
                if (++result.redirects > MAX_REDIRECTS) {
                    throw new IOException("리다이렉트가 " + MAX_REDIRECTS + "번을 넘었습니다");
                }
                checkAllowed(next);
                if (result.status != 307 && result.status != 308 && !"HEAD".equals(method)) {
                    method = "GET";
                    sendBody = false;
                }
                uri = next;
            }
        } catch (Exception e) {
            result.error = e;
            if (result.errorType == null) {
                result.errorType = ErrorType.of(e);
            }
        }
    }

    private static HttpUriRequestBase message(CallRequest request, URI uri, String method, boolean sendBody,
                                              boolean sameOrigin, String requestId, String trace) {
        HttpUriRequestBase message = new HttpUriRequestBase(method, uri);
        message.setConfig(config(request));
        message.setHeader("X-Request-Id", requestId);
        if (trace != null) {
            message.setHeader("traceparent", trace);
        }
        if (request.headers != null) {
            request.headers.forEach((name, value) -> {
                // 다른 서버로 넘어가면 인증 정보를 보내지 않는다
                if (sameOrigin || !HeaderMask.isSecret(name)) {
                    message.setHeader(name, value);
                }
            });
        }
        if (!request.keepAlive) {
            message.setHeader("Connection", "close");
        }
        if (sendBody) {
            message.setEntity(new ByteArrayEntity(request.body.getBytes(StandardCharsets.UTF_8), null));
            if (!message.containsHeader("Content-Type")) {
                message.setHeader("Content-Type", "application/json");
            }
        }
        return message;
    }

    /** 연결 제한 시간 설정은 새 버전에서 ConnectionConfig로 옮겨졌지만, 세 세대 모두에 있는 것은 이쪽이다. */
    @SuppressWarnings("deprecation")
    private static RequestConfig config(CallRequest request) {
        return RequestConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(request.connectTimeoutMs))
                .setConnectionRequestTimeout(Timeout.ofMilliseconds(request.connectTimeoutMs))
                .setResponseTimeout(Timeout.ofMilliseconds(request.readTimeoutMs))
                .build();
    }

    /** 응답을 읽고, 리다이렉트면 다음 주소를 돌려준다. */
    @SuppressWarnings("deprecation")
    private URI exchange(HttpUriRequestBase message, URI uri, CallResult result, long start, long deadline)
            throws IOException {
        AtomicBoolean timedOut = new AtomicBoolean();
        ScheduledFuture<?> guardTimer = watchdog.schedule(() -> {
            timedOut.set(true);
            message.cancel();
        }, Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        CURRENT_PORT.set(port(uri));
        try (CloseableHttpResponse response = client.execute(message)) {
            result.firstByteMs = millis(start);
            result.status = response.getCode();
            result.headers.clear();
            for (Header header : response.getHeaders()) {
                result.headers.merge(header.getName(), HeaderMask.value(header.getName(), header.getValue()),
                        (a, b) -> a + ", " + b);
            }
            if (response.getEntity() != null) {
                read(response.getEntity().getContent(), result);
            }
            Header location = response.getFirstHeader("Location");
            boolean redirect = result.status >= 301 && result.status <= 308 && result.status != 304
                    && result.status != 305 && result.status != 306;
            return redirect && location != null ? parse(uri.resolve(location.getValue()).toString()) : null;
        } catch (IOException | RuntimeException e) {
            if (timedOut.get()) {
                result.errorType = ErrorType.TOTAL_TIMEOUT;
            }
            throw e;
        } finally {
            CURRENT_PORT.remove();
            guardTimer.cancel(false);
        }
    }

    private static void read(InputStream in, CallResult result) throws IOException {
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        result.bytes = 0;
        try {
            for (int n; (n = in.read(buffer)) > 0; ) {
                kept.write(buffer, 0, Math.min(n, BODY_LIMIT - kept.size()));
                result.bytes += n;
                if (result.bytes > READ_LIMIT) {
                    throw new IOException("응답이 " + READ_LIMIT / 1024 / 1024 + "MB를 넘어 중단했습니다");
                }
            }
        } finally {
            // 도중에 끊겨도 받은 데까지는 보여준다
            result.truncated = result.bytes > kept.size();
            result.body = new String(kept.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static boolean sameOrigin(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost().equalsIgnoreCase(b.getHost())
                && port(a) == port(b);
    }

    /** 쿼리에는 키나 개인정보가 들어갈 수 있어 이력에 남기지 않는다. */
    static String withoutQuery(URI uri) {
        String url = uri.toString();
        int end = url.indexOf('?');
        return end < 0 ? url : url.substring(0, end) + "?...";
    }

    private static double millis(long start) {
        return Math.round((System.nanoTime() - start) / 10_000.0) / 100.0;
    }

    public Map<String, Object> poolSnapshot() {
        PoolStats stats = pool.getTotalStats();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", stats.getLeased());
        result.put("idle", stats.getAvailable());
        result.put("pending", stats.getPending());
        result.put("max", stats.getMax());
        return result;
    }

    @Override
    public void destroy() throws IOException {
        watchdog.shutdownNow();
        client.close();
    }
}
