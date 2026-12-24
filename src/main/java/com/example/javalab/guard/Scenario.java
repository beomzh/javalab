package com.example.javalab.guard;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 장애 시나리오의 성격. 실행 가능 여부는 이 값으로 정해진다. */
public final class Scenario {

    /** HIGH는 chaos 프로필에서만 실행되고, 화면에서는 실행하기 전에 한 번 더 묻는다. */
    public enum Risk { LOW, MEDIUM, HIGH }

    /** 피해가 미치는 범위. JVM 범위는 chaos.exclusive-jvm을 false로 두면 차단된다. */
    public enum Scope { APP, JVM, HOST, DATABASE }

    public static final Scenario CPU_SPIKE = new Scenario("cpu-spike", "CPU 부하", Risk.MEDIUM, Scope.HOST);
    public static final Scenario CONN_MONITOR = new Scenario("conn-monitor", "연결 감시", Risk.LOW, Scope.APP);
    public static final Scenario CALL_BURST = new Scenario("call-burst", "반복 호출", Risk.MEDIUM, Scope.APP);
    public static final Scenario FAULT_SERVER = new Scenario("fault-server", "고장 난 서버", Risk.LOW, Scope.APP);

    public static final Scenario HEAP = new Scenario("heap", "힙 메모리 고갈", Risk.HIGH, Scope.JVM);
    public static final Scenario METASPACE = new Scenario("metaspace", "Metaspace 고갈", Risk.HIGH, Scope.JVM);
    public static final Scenario DIRECT = new Scenario("direct", "Direct 메모리 고갈", Risk.HIGH, Scope.JVM);
    public static final Scenario GC = new Scenario("gc", "강제 GC", Risk.LOW, Scope.JVM);
    public static final Scenario STACK_OVERFLOW = new Scenario("stack-overflow", "스택 오버플로", Risk.MEDIUM, Scope.APP);
    public static final Scenario THREAD_STARVE = new Scenario("thread-starve", "WAS 스레드 고갈", Risk.HIGH, Scope.JVM);
    public static final Scenario THREAD_CREATE = new Scenario("thread-create", "대량 스레드", Risk.HIGH, Scope.JVM);
    public static final Scenario DEADLOCK = new Scenario("deadlock", "데드락 (중지 가능)", Risk.HIGH, Scope.APP);
    public static final Scenario DEADLOCK_SYNCHRONIZED =
            new Scenario("deadlock-synchronized", "데드락 (재시작 필요)", Risk.HIGH, Scope.JVM);
    public static final Scenario LOG_FLOOD = new Scenario("log-flood", "로그 폭탄", Risk.MEDIUM, Scope.HOST);
    public static final Scenario DISK_FILL = new Scenario("disk-fill", "디스크 채우기", Risk.HIGH, Scope.HOST);

    /** 사전 점검에 보여줄 전체 목록. */
    public static final List<Scenario> ALL = Collections.unmodifiableList(
            Arrays.asList(CPU_SPIKE, HEAP, METASPACE, DIRECT, GC, STACK_OVERFLOW, THREAD_STARVE, THREAD_CREATE,
                    DEADLOCK, DEADLOCK_SYNCHRONIZED, LOG_FLOOD, DISK_FILL, CONN_MONITOR, CALL_BURST, FAULT_SERVER));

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
