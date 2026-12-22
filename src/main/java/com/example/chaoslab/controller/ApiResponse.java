package com.example.chaoslab.controller;

import org.slf4j.MDC;

import java.util.LinkedHashMap;
import java.util.Map;

/** 모든 /api 응답의 공통 형식. */
public final class ApiResponse {

    private ApiResponse() {
    }

    public static Map<String, Object> ok(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", true);
        body.put("data", data);
        body.put("requestId", MDC.get("requestId"));
        return body;
    }

    public static Map<String, Object> error(String code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("error", error);
        body.put("requestId", MDC.get("requestId"));
        return body;
    }
}
