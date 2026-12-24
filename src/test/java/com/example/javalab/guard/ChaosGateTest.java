package com.example.javalab.guard;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChaosGateTest {

    @Test
    void allowsEverythingByDefault() {
        ChaosGate gate = new ChaosGate(false);
        assertThat(Scenario.ALL).allMatch(scenario -> gate.denial(scenario) == null);
    }

    @Test
    void blocksOnlyJvmScopeWhenShared() {
        ChaosGate gate = new ChaosGate(true);
        for (Scenario scenario : Scenario.ALL) {
            ChaosException denial = gate.denial(scenario);
            if (scenario.getScope() == Scenario.Scope.JVM) {
                assertThat(denial.getCode()).as(scenario.getId()).isEqualTo("PREFLIGHT_BLOCKED");
            } else {
                assertThat(denial).as(scenario.getId()).isNull();
            }
        }
    }
}
