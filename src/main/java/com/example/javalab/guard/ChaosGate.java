package com.example.javalab.guard;

import com.example.javalab.env.RuntimeEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 다른 앱과 JVM을 나눠 쓴다고 설정하면 JVM 전체에 영향을 주는 테스트를 막는다. */
@Component
public class ChaosGate {

    private final boolean sharedJvm;

    @Autowired
    public ChaosGate(RuntimeEnvironment runtime) {
        this(runtime.isSharedJvm());
    }

    ChaosGate(boolean sharedJvm) {
        this.sharedJvm = sharedJvm;
    }

    /** 실행할 수 없으면 이유를 담은 예외, 가능하면 null. */
    public ChaosException denial(Scenario scenario) {
        if (scenario.getScope() == Scenario.Scope.JVM && sharedJvm) {
            return new ChaosException(409, "PREFLIGHT_BLOCKED",
                    "다른 앱과 JVM을 함께 쓰도록 설정돼 있어 실행할 수 없습니다. 막지 않으려면 chaos.exclusive-jvm을 지우거나 true로 바꾸세요");
        }
        return null;
    }
}
