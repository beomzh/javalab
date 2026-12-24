package com.example.javalab.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChaosGateTest {

    private final Scenario high = new Scenario("a", "a", Scenario.Risk.HIGH, Scenario.Scope.APP);
    private final Scenario medium = new Scenario("b", "b", Scenario.Risk.MEDIUM, Scenario.Scope.HOST);
    private final Scenario jvm = new Scenario("c", "c", Scenario.Risk.HIGH, Scenario.Scope.JVM);

    @Test
    void safeModeNeverRunsHighRisk() {
        ChaosGate gate = new ChaosGate(false, false);
        assertThat(gate.denial(high).getCode()).isEqualTo("CHAOS_DISABLED");
        assertThat(gate.denial(medium)).isNull();
    }

    @Test
    void chaosProfileRunsHighRiskRightAway() {
        ChaosGate gate = new ChaosGate(true, false);
        assertThat(gate.denial(high)).isNull();
        assertThat(gate.denial(jvm)).isNull();
    }

    @Test
    void sharedJvmBlocksJvmScopeEvenWithChaosProfile() {
        ChaosGate gate = new ChaosGate(true, true);
        assertThat(gate.denial(jvm).getCode()).isEqualTo("PREFLIGHT_BLOCKED");
        assertThat(gate.denial(high)).isNull();
    }
}
