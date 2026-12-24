package com.example.javalab.guard;

import com.example.javalab.env.RuntimeEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** 위험 기능을 쓸 수 있는 환경인지 본다. chaos 프로필이 없거나 다른 앱과 JVM을 나눠 쓴다고 설정하면 막는다. */
@Component
public class ChaosGate {

    public enum Mode { SAFE, ENABLED }

    private final Mode mode;
    private final boolean sharedJvm;

    @Autowired
    public ChaosGate(Environment environment, RuntimeEnvironment runtime) {
        this(Arrays.asList(environment.getActiveProfiles()).contains("chaos"), runtime.isSharedJvm());
    }

    ChaosGate(boolean chaosProfile, boolean sharedJvm) {
        this.mode = chaosProfile ? Mode.ENABLED : Mode.SAFE;
        this.sharedJvm = sharedJvm;
    }

    /** 실행할 수 없으면 이유를 담은 예외, 가능하면 null. */
    public ChaosException denial(Scenario scenario) {
        if (scenario.getScope() == Scenario.Scope.JVM && sharedJvm) {
            return new ChaosException(409, "PREFLIGHT_BLOCKED",
                    "다른 앱과 JVM을 함께 쓰도록 설정돼 있어 실행할 수 없습니다. 막지 않으려면 chaos.exclusive-jvm을 지우거나 true로 바꾸세요");
        }
        if (scenario.getRisk() == Scenario.Risk.HIGH && mode == Mode.SAFE) {
            return new ChaosException(403, "CHAOS_DISABLED", "안전 모드입니다. chaos 프로필로 실행해야 쓸 수 있습니다");
        }
        return null;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        return result;
    }
}
