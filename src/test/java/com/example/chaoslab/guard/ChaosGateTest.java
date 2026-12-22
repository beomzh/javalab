package com.example.chaoslab.guard;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChaosGateTest {

    private final AtomicLong now = new AtomicLong();
    private final Scenario high = new Scenario("a", "a", Scenario.Risk.HIGH, Scenario.Scope.APP);
    private final Scenario medium = new Scenario("b", "b", Scenario.Risk.MEDIUM, Scenario.Scope.HOST);
    private final Scenario jvm = new Scenario("c", "c", Scenario.Risk.HIGH, Scenario.Scope.JVM);

    @Test
    void safeModeNeverRunsHighRisk() {
        ChaosGate gate = new ChaosGate(false, false, 30, now::get);
        assertThat(gate.denial(high).getCode()).isEqualTo("CHAOS_DISABLED");
        assertThat(gate.denial(medium)).isNull();
        assertThatThrownBy(gate::unlock).isInstanceOf(ChaosException.class);
    }

    @Test
    void startsLockedAndLocksAgainAfterTimeout() {
        ChaosGate gate = new ChaosGate(true, false, 30, now::get);
        assertThat(gate.denial(high).getCode()).isEqualTo("CHAOS_LOCKED");
        gate.unlock();
        assertThat(gate.denial(high)).isNull();
        now.addAndGet(TimeUnit.MINUTES.toNanos(29));
        assertThat(gate.expire()).isFalse();
        now.addAndGet(TimeUnit.MINUTES.toNanos(1));
        assertThat(gate.denial(high).getCode()).isEqualTo("CHAOS_LOCKED");
        assertThat(gate.expire()).isTrue();
        assertThat(gate.expire()).isFalse();
    }

    @Test
    void sharedJvmBlocksJvmScopeEvenWhenUnlocked() {
        ChaosGate gate = new ChaosGate(true, true, 30, now::get);
        gate.unlock();
        assertThat(gate.denial(jvm).getCode()).isEqualTo("PREFLIGHT_BLOCKED");
        assertThat(gate.denial(high)).isNull();
    }
}
