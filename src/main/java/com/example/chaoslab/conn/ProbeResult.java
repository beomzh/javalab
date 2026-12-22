package com.example.chaoslab.conn;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/** 단계별 점검 결과. 한 단계가 실패하면 다음 단계는 실행하지 않는다. */
public final class ProbeResult {

    /** 단계가 실패해 점검을 끝낸다. 결과에는 이미 기록돼 있다. */
    static final class StageFailed extends Exception {
        StageFailed() {
            super(null, null, false, false);
        }
    }

    /** 예외 없이 실패를 알릴 때 쓴다. */
    static final class Unexpected extends Exception {
        private final ErrorType type;

        Unexpected(ErrorType type, String message) {
            super(message);
            this.type = type;
        }
    }

    private final String target;
    private final OffsetDateTime time = OffsetDateTime.now();
    private final List<Map<String, Object>> stages = new ArrayList<>();
    private String failedStage;
    private ErrorType errorType;
    private long totalNanos;

    ProbeResult(String target) {
        this.target = target;
    }

    /** 반환값이 detail에 들어간다. 값을 다음 단계에서 써야 하면 호출하는 쪽에서 보관한다. */
    void stage(String name, Callable<String> action) throws StageFailed {
        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("name", name);
        long start = System.nanoTime();
        try {
            String detail = action.call();
            finish(stage, true, start);
            stage.put("detail", detail);
        } catch (Exception | LinkageError e) {
            finish(stage, false, start);
            errorType = e instanceof Unexpected ? ((Unexpected) e).type : ErrorType.of(e);
            failedStage = name;
            stage.put("errorType", errorType);
            stage.put("message", shorten(e));
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException) {
                    stage.put("sqlState", ((SQLException) cause).getSQLState());
                    stage.put("vendorCode", ((SQLException) cause).getErrorCode());
                    break;
                }
            }
            throw new StageFailed();
        }
    }

    private void finish(Map<String, Object> stage, boolean ok, long start) {
        long nanos = System.nanoTime() - start;
        totalNanos += nanos;
        stage.put("ok", ok);
        stage.put("ms", millis(nanos));
        stages.add(stage);
    }

    static double millis(long nanos) {
        return Math.round(nanos / 10_000.0) / 100.0;
    }

    private static String shorten(Throwable e) {
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage().trim();
        return message.length() > 300 ? message.substring(0, 300) + "..." : message;
    }

    boolean isOk() {
        return failedStage == null;
    }

    ErrorType errorType() {
        return errorType;
    }

    double totalMillis() {
        return millis(totalNanos);
    }

    Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("target", target);
        result.put("time", time.toString());
        result.put("ok", isOk());
        result.put("ms", totalMillis());
        result.put("failedStage", failedStage);
        result.put("errorType", errorType);
        result.put("hint", errorType == null ? null : errorType.hint());
        result.put("stages", stages);
        return result;
    }
}
