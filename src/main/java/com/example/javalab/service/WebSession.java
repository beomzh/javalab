package com.example.javalab.service;

/** 현재 요청의 서버 세션. 서블릿 타입이 세대마다 달라 구현은 platform에 둔다. */
public interface WebSession {

    /** 유효한 세션의 ID. 세션이 없으면 만들지 않고 null. */
    String id();

    /** 브라우저가 보낸 세션 ID. 이 서버가 모르는 ID일 수도 있다. */
    String requestedId();

    Object get(String name);

    /** 세션이 없으면 새로 만든다. */
    void set(String name, Object value);

    void invalidate();
}
