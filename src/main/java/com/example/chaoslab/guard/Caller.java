package com.example.chaoslab.guard;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;

/** 요청한 사람. operator는 본인이 적는 값이라 참고용이고, ip가 함께 남는다. */
public final class Caller {

    public static final String HEADER = "X-Operator";
    public static final String PATH_ATTRIBUTE = "chaos.path";
    public static final String QUERY_ATTRIBUTE = "chaos.query";
    public static final Caller SYSTEM = new Caller("system", "-");

    private static final int MAX_LENGTH = 40;
    private static final ThreadLocal<Caller> CURRENT = new ThreadLocal<>();

    private final String operator;
    private final String ip;

    private Caller(String operator, String ip) {
        this.operator = operator;
        this.ip = ip;
    }

    public static Caller of(String header, String ip) {
        return new Caller(clean(header), ip);
    }

    public static Caller current() {
        Caller caller = CURRENT.get();
        return caller == null ? SYSTEM : caller;
    }

    public static void set(Caller caller) {
        if (caller == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(caller);
        }
    }

    /** HTTP 헤더에는 한글을 넣을 수 없어 화면에서 URL 인코딩해 보낸다. */
    private static String clean(String header) {
        if (header == null) {
            return "";
        }
        String value = header;
        try {
            value = URLDecoder.decode(header, "UTF-8");
        } catch (IllegalArgumentException | UnsupportedEncodingException e) {
            // 인코딩되지 않은 값이면 받은 그대로 쓴다
        }
        value = value.replaceAll("\\p{Cntrl}", "").trim();
        return value.length() > MAX_LENGTH ? value.substring(0, MAX_LENGTH) : value;
    }

    public String getOperator() {
        return operator;
    }

    public String getIp() {
        return ip;
    }
}
