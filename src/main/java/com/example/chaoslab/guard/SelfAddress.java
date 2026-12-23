package com.example.chaoslab.guard;

/** 요청이 실제로 들어온 주소. 자기 자신을 부를 때 쓴다. 프록시 뒤에서도 WAS의 주소와 포트다. */
public final class SelfAddress {

    public static final String ATTRIBUTE = "chaos.self";

    private final String host;
    private final int port;
    private final String contextPath;

    public SelfAddress(String host, int port, String contextPath) {
        this.host = host;
        this.port = port;
        this.contextPath = contextPath;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getContextPath() {
        return contextPath;
    }
}
