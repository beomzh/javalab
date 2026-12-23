package com.example.chaoslab.job;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 실행 중이거나 끝난 장애 하나. */
public final class Job {

    public enum State { RUNNING, COMPLETED, STOPPED, EXPIRED, FAILED }

    /** 장애를 일으키는 작업. 중지 요청이 오면 스레드가 인터럽트되고 isStopRequested가 true가 된다. */
    public interface Body {
        void run(Job job) throws Exception;
    }

    private final String id;
    private final String scenario;
    private final String title;
    private final Map<String, Object> params;
    private final OffsetDateTime startedAt = OffsetDateTime.now();
    private final OffsetDateTime expiresAt;

    private volatile State state = State.RUNNING;
    private volatile State stopReason;
    private volatile OffsetDateTime endedAt;
    private volatile String error;
    private volatile Object result;
    private volatile Thread thread;

    Job(String id, String scenario, String title, Map<String, Object> params, long ttlSeconds) {
        this.id = id;
        this.scenario = scenario;
        this.title = title;
        this.params = params;
        this.expiresAt = startedAt.plusSeconds(ttlSeconds);
    }

    synchronized void start(Body body, Runnable onEnd) {
        thread = new Thread(() -> execute(body, onEnd), "chaos-" + id);
        thread.setDaemon(true);
        thread.start();
    }

    private void execute(Body body, Runnable onEnd) {
        State result = State.COMPLETED;
        try {
            body.run(this);
        } catch (Throwable e) {
            // OOM 같은 Error도 시나리오의 결과이므로 여기서 기록한다
            if (stopReason == null) {
                result = State.FAILED;
                error = e.toString();
            }
        }
        endedAt = OffsetDateTime.now();
        state = stopReason != null ? stopReason : result;
        onEnd.run();
    }

    /** 먼저 온 이유가 남는다. */
    synchronized void requestStop(State reason) {
        if (state != State.RUNNING || stopReason != null) {
            return;
        }
        stopReason = reason;
        if (thread != null) {
            thread.interrupt();
        }
    }

    /** 작업이 끝난 것만이 아니라 스레드가 사라질 때까지 기다린다. */
    boolean await(long millis) throws InterruptedException {
        // join(0)은 끝없이 기다리라는 뜻이다
        thread.join(Math.max(1, millis));
        return !thread.isAlive();
    }

    public boolean isStopRequested() {
        return stopReason != null;
    }

    /** 진행 상황이나 결과. 실행 중에도 화면에 보이므로 바뀌지 않는 값을 넣는다. */
    public void setResult(Object result) {
        this.result = result;
    }

    /** 중지되거나 만료될 때까지 지금 상태를 유지한다. 그때 InterruptedException으로 빠져나간다. */
    public void hold() throws InterruptedException {
        while (!isStopRequested()) {
            Thread.sleep(1000);
        }
    }

    public String getId() {
        return id;
    }

    public String getScenario() {
        return scenario;
    }

    public State getState() {
        return state;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("scenario", scenario);
        result.put("title", title);
        result.put("params", params);
        result.put("state", state);
        result.put("stopRequested", isStopRequested());
        result.put("startedAt", startedAt.toString());
        result.put("expiresAt", expiresAt.toString());
        result.put("endedAt", endedAt == null ? null : endedAt.toString());
        result.put("error", error);
        result.put("result", this.result);
        return result;
    }
}
