package com.example.chaoslab.conn;

import com.example.chaoslab.guard.AuditLog;
import com.example.chaoslab.guard.Caller;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.ChaosProperties;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.OutboundGuard;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import com.example.chaoslab.util.Stats;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;

import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** 연결 대상을 관리하고 점검한다. */
@Service
public class ConnectionService implements DisposableBean {

    private static final int MAX_TARGETS = 50;
    private static final int ALL_TIMEOUT_SECONDS = 30;
    private static final int REPEAT_SECONDS = 30;
    private static final int KEEP_CHANGES = 100;

    private final Prober prober;
    private final OutboundGuard guard;
    private final AuditLog audit;
    private final ScenarioRunner runner;
    private final Limits limits;
    private final Map<String, Target> targets = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Map<String, Object>> last = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor executor;

    public ConnectionService(ChaosProperties properties, Prober prober, OutboundGuard guard, AuditLog audit,
                             ScenarioRunner runner, Limits limits) {
        this.prober = prober;
        this.guard = guard;
        this.audit = audit;
        this.runner = runner;
        this.limits = limits;

        Target primary = new Target();
        primary.setId(Prober.PRIMARY);
        primary.setType(Target.Type.JDBC);
        primary.setJndiName("spring.datasource");
        targets.put(primary.getId(), primary);
        for (Target target : properties.getTargets()) {
            validate(target);
            if (targets.putIfAbsent(target.getId(), target) != null) {
                throw new IllegalArgumentException("chaos.targets의 id가 겹칩니다: " + target.getId());
            }
        }

        this.executor = new ThreadPoolExecutor(8, 8, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "chaos-probe");
            thread.setDaemon(true);
            return thread;
        });
        executor.allowCoreThreadTimeOut(true);
    }

    private static void validate(Target target) {
        require(target.getId() != null && target.getId().matches("[A-Za-z0-9_-]{1,40}"),
                "id는 영문, 숫자, -, _로 40자까지 쓸 수 있습니다");
        require(target.getType() != null, "type이 필요합니다");
        if (target.getJndiName() != null) {
            // rmi:, ldap: 이름은 외부에서 클래스를 읽어올 수 있다
            require(target.getType() == Target.Type.JDBC && target.getJndiName().startsWith("java:"),
                    "jndi-name은 JDBC 대상에서 java:로 시작하는 이름만 쓸 수 있습니다");
            return;
        }
        if (target.getType() == Target.Type.HTTP) {
            require(target.getUrl() != null && target.getUrl().matches("(?i)https?://[^\\s@]+"),
                    "url은 http:// 또는 https://로 시작하고 계정 정보가 없어야 합니다");
            try {
                require(target.endpointHost() != null, "url에 주소가 없습니다");
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("url 형식이 맞지 않습니다");
            }
            return;
        }
        require(target.getHost() != null && target.getHost().matches("[A-Za-z0-9._:\\[\\]-]{1,253}"), "host가 필요합니다");
        if (target.getType() != Target.Type.DNS) {
            require(target.getPort() >= 1 && target.getPort() <= 65535, "port는 1 이상 65535 이하여야 합니다");
        }
        if (target.getType() == Target.Type.JDBC) {
            JdbcVendor.of(target.getVendor());
        }
        if (target.getType() == Target.Type.JDBC || target.getType() == Target.Type.MONGO) {
            // 드라이버 옵션을 끼워 넣지 못하게 이름에 쓸 수 있는 문자만 받는다
            require(target.getDatabase() != null && target.getDatabase().matches("[A-Za-z0-9_.$-]{1,64}"),
                    "database는 영문, 숫자, _ . $ -로 64자까지 쓸 수 있습니다");
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Target target : copy()) {
            Map<String, Object> item = target.snapshot();
            item.put("last", last.get(target.getId()));
            result.add(item);
        }
        return result;
    }

    private List<Target> copy() {
        synchronized (targets) {
            return new ArrayList<>(targets.values());
        }
    }

    public Map<String, Object> add(Target target) {
        try {
            validate(target);
            require(target.getJndiName() == null, "JNDI 대상은 서버 설정 파일에서만 등록할 수 있습니다");
        } catch (IllegalArgumentException e) {
            throw new ChaosException(400, "BAD_REQUEST", e.getMessage());
        }
        try {
            guard.resolve(target.endpointHost(), target.endpointPort());
        } catch (UnknownHostException e) {
            // 이름을 못 찾는 상황도 점검 대상이므로 등록은 받는다
        }
        synchronized (targets) {
            if (targets.containsKey(target.getId())) {
                throw new ChaosException(409, "ALREADY_EXISTS", "이미 있는 id입니다: " + target.getId());
            }
            if (targets.size() >= MAX_TARGETS) {
                throw ChaosException.limit("대상은 " + MAX_TARGETS + "개까지 등록할 수 있습니다");
            }
            targets.put(target.getId(), target);
        }
        audit.record("TARGET_ADD", Caller.current(), null, null, target.snapshot().get("address"));
        return target.snapshot();
    }

    public void remove(String id) {
        if (Prober.PRIMARY.equals(id)) {
            throw new ChaosException(400, "BAD_REQUEST", "기본 DB는 삭제할 수 없습니다");
        }
        find(id);
        targets.remove(id);
        last.remove(id);
        audit.record("TARGET_REMOVE", Caller.current(), null, null, id);
    }

    public Target find(String id) {
        Target target = targets.get(id);
        if (target == null) {
            throw new ChaosException(404, "TARGET_NOT_FOUND", "없는 대상입니다: " + id);
        }
        return target;
    }

    /** 한 번이면 단계별 결과를, 여러 번이면 마지막 결과와 통계를 돌려준다. */
    public Map<String, Object> test(String id, int count, int intervalMs) {
        Target target = find(id);
        Limits.require("count", count, 100);
        Limits.require("intervalMs", intervalMs, 0, 10_000);
        if ((long) (count - 1) * intervalMs > REPEAT_SECONDS * 1000L) {
            throw ChaosException.limit("반복 점검은 " + REPEAT_SECONDS + "초 안에 끝나야 합니다. 더 길게 보려면 연결 감시를 쓰세요");
        }
        audit.requireRecord("CONN_TEST", Caller.current(), null, null, id);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(REPEAT_SECONDS);
        List<Double> millis = new ArrayList<>();
        int done = 0;
        Map<String, Object> result = null;
        while (done < count && (done == 0 || System.nanoTime() < deadline)) {
            ProbeResult probe = probe(target);
            done++;
            result = probe.snapshot();
            if (probe.isOk()) {
                millis.add(probe.totalMillis());
            }
            if (done < count && intervalMs > 0) {
                try {
                    Thread.sleep(intervalMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (count > 1) {
            Map<String, Object> repeat = new LinkedHashMap<>();
            repeat.put("requested", count);
            repeat.put("done", done);
            repeat.put("succeeded", millis.size());
            repeat.put("ms", Stats.of(millis));
            result.put("repeat", repeat);
        }
        return result;
    }

    private ProbeResult probe(Target target) {
        ProbeResult result = prober.probe(target);
        last.put(target.getId(), result.snapshot());
        return result;
    }

    public List<Map<String, Object>> testAll() {
        audit.requireRecord("CONN_TEST", Caller.current(), null, null, "전체");
        List<Map<String, Object>> result = new ArrayList<>();
        try {
            probeAll(copy()).forEach((id, probe) -> {
                if (probe != null) {
                    result.add(probe.snapshot());
                    return;
                }
                Map<String, Object> late = new LinkedHashMap<>();
                late.put("target", id);
                late.put("ok", false);
                late.put("errorType", ErrorType.TOTAL_TIMEOUT);
                late.put("hint", ALL_TIMEOUT_SECONDS + "초 안에 끝나지 않았습니다");
                last.put(id, late);
                result.add(late);
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ChaosException(503, "INTERRUPTED", "점검이 중단됐습니다");
        }
        return result;
    }

    /** 제한 시간 안에 끝나지 않은 대상의 값은 null이다. 한 대상이 멈춰도 나머지 결과는 나온다. */
    private Map<String, ProbeResult> probeAll(Collection<Target> all) throws InterruptedException {
        List<Callable<ProbeResult>> tasks = new ArrayList<>();
        for (Target target : all) {
            tasks.add(() -> probe(target));
        }
        List<Future<ProbeResult>> futures = executor.invokeAll(tasks, ALL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        Map<String, ProbeResult> result = new LinkedHashMap<>();
        int index = 0;
        for (Target target : all) {
            Future<ProbeResult> future = futures.get(index++);
            try {
                result.put(target.getId(), future.get());
            } catch (ExecutionException | CancellationException e) {
                result.put(target.getId(), null);
            }
        }
        return result;
    }

    /** 주기적으로 전체를 점검하며 끊기고 복구된 시각만 남긴다. */
    public Job monitor(int intervalSeconds, int minutes) {
        Limits.require("intervalSeconds", intervalSeconds, 3600);
        Limits.require("minutes", minutes, limits.get(Limits.Key.JOB_MINUTES));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("intervalSeconds", intervalSeconds);
        params.put("minutes", minutes);
        return runner.start(Scenario.CONN_MONITOR, params, minutes * 60L, job -> watch(job, intervalSeconds));
    }

    private void watch(Job job, int intervalSeconds) throws InterruptedException {
        Map<String, Boolean> state = new LinkedHashMap<>();
        List<Map<String, Object>> changes = new ArrayList<>();
        for (int round = 1; !job.isStopRequested(); round++) {
            for (Map.Entry<String, ProbeResult> entry : probeAll(copy()).entrySet()) {
                boolean ok = entry.getValue() != null && entry.getValue().isOk();
                Boolean before = state.put(entry.getKey(), ok);
                // 처음부터 정상인 대상은 기록하지 않는다
                if (before == null ? !ok : before != ok) {
                    Map<String, Object> change = new LinkedHashMap<>();
                    change.put("time", java.time.OffsetDateTime.now().toString());
                    change.put("target", entry.getKey());
                    change.put("ok", ok);
                    change.put("errorType", entry.getValue() == null
                            ? ErrorType.TOTAL_TIMEOUT : entry.getValue().errorType());
                    changes.add(change);
                    if (changes.size() > KEEP_CHANGES) {
                        changes.remove(0);
                    }
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("rounds", round);
            result.put("failing", state.values().stream().filter(ok -> !ok).count());
            result.put("changes", new ArrayList<>(changes));
            job.setResult(result);
            TimeUnit.SECONDS.sleep(intervalSeconds);
        }
    }

    @Override
    public void destroy() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(3, TimeUnit.SECONDS);
    }
}
