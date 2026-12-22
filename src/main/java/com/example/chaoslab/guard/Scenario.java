package com.example.chaoslab.guard;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 장애 시나리오의 성격. 실행 가능 여부는 이 값으로 정해진다. */
public final class Scenario {

    /** HIGH는 chaos 프로필에서 잠금을 풀어야 실행된다. */
    public enum Risk { LOW, MEDIUM, HIGH }

    /** 피해가 미치는 범위. JVM 범위는 다른 앱과 JVM을 나눠 쓰면 차단된다. */
    public enum Scope { APP, JVM, HOST, DATABASE }

    public static final Scenario CPU_SPIKE = new Scenario("cpu-spike", "CPU 부하", Risk.MEDIUM, Scope.HOST);
    public static final Scenario CONN_MONITOR = new Scenario("conn-monitor", "연결 감시", Risk.LOW, Scope.APP);
    public static final Scenario CALL_BURST = new Scenario("call-burst", "반복 호출", Risk.MEDIUM, Scope.APP);
    public static final Scenario FAULT_SERVER = new Scenario("fault-server", "고장 난 서버", Risk.LOW, Scope.APP);

    /** 사전 점검에 보여줄 전체 목록. */
    public static final List<Scenario> ALL = Collections.unmodifiableList(
            Arrays.asList(CPU_SPIKE, CONN_MONITOR, CALL_BURST, FAULT_SERVER));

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
