package com.example.chaoslab.guard;

/** 요청을 거부한 이유. code와 HTTP 상태를 그대로 응답에 쓴다. */
public class ChaosException extends RuntimeException {

    private final int status;
    private final String code;

    public ChaosException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ChaosException limit(String message) {
        return new ChaosException(400, "LIMIT_EXCEEDED", message);
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
