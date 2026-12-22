package com.example.chaoslab.call;

import com.example.chaoslab.conn.ErrorType;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 호출 결과. 재시도했으면 마지막 시도의 결과와 시도별 요약이 함께 있다. */
public final class CallResult {

    final OffsetDateTime time = OffsetDateTime.now();
    final String method;
    final String url;
    final String requestId;
    final List<Map<String, Object>> attempts = new ArrayList<>();
    final Map<String, String> headers = new LinkedHashMap<>();
    int status;
    String body;
    long bytes;
    boolean truncated;
    double firstByteMs;
    double totalMs;
    int redirects;
    Exception error;
    ErrorType errorType;

    CallResult(String method, String url, String requestId) {
        this.method = method;
        this.url = url;
        this.requestId = requestId;
    }

    /** 새로 시도하기 전에 지난 시도의 값을 비운다. */
    void clear() {
        headers.clear();
        status = 0;
        body = null;
        bytes = 0;
        truncated = false;
        firstByteMs = 0;
        redirects = 0;
        error = null;
        errorType = null;
    }

    public int status() {
        return status;
    }

    public String body() {
        return body;
    }

    public Exception error() {
        return error;
    }

    public ErrorType errorType() {
        return errorType;
    }

    public double totalMs() {
        return totalMs;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("time", time.toString());
        result.put("method", method);
        result.put("url", url);
        result.put("requestId", requestId);
        result.put("ok", errorType == null);
        result.put("status", status == 0 ? null : status);
        result.put("errorType", errorType);
        result.put("message", error == null ? null : String.valueOf(error.getMessage()));
        result.put("hint", errorType == null ? null : errorType.hint());
        result.put("firstByteMs", firstByteMs);
        result.put("totalMs", totalMs);
        result.put("redirects", redirects);
        result.put("attempts", attempts);
        result.put("headers", headers);
        result.put("bytes", bytes);
        result.put("body", body);
        result.put("bodyTruncated", truncated);
        return result;
    }
}
