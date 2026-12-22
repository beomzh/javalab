package com.example.chaoslab.call;

import java.util.LinkedHashMap;
import java.util.Map;

/** 보낼 호출. JSON 요청을 그대로 받는다. */
public class CallRequest {

    public String method = "GET";
    public String url;
    public Map<String, String> headers = new LinkedHashMap<>();
    public String body;
    public int connectTimeoutMs = 3000;
    public int readTimeoutMs = 5000;
    /** 실패했을 때 더 시도할 횟수. 연결 오류와 502, 503, 504만 다시 시도한다. */
    public int retry;
    public int retryDelayMs = 500;
    public boolean keepAlive = true;
    public boolean followRedirects;
}
