package com.example.chaoslab.guard;

/** 장애 시나리오의 성격. 실행 가능 여부는 이 값으로 정해진다. */
public final class Scenario {

    /** HIGH는 chaos 프로필에서 잠금을 풀어야 실행된다. */
    public enum Risk { LOW, MEDIUM, HIGH }

    /** 피해가 미치는 범위. JVM 범위는 다른 앱과 JVM을 나눠 쓰면 차단된다. */
    public enum Scope { APP, JVM, HOST, DATABASE }

    private final String id;
    private final String title;
    private final Risk risk;
    private final Scope scope;

    public Scenario(String id, String title, Risk risk, Scope scope) {
        this.id = id;
        this.title = title;
        this.risk = risk;
        this.scope = scope;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public Risk getRisk() {
        return risk;
    }

    public Scope getScope() {
        return scope;
    }
}
