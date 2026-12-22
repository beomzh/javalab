package com.example.chaoslab.guard;

import com.example.chaoslab.env.RuntimeEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** 위험 기능의 잠금. chaos 프로필이어도 잠긴 채로 시작하고, 풀면 정해진 시간 뒤 다시 잠긴다. */
@Component
public class ChaosGate {

    public enum Mode { SAFE, LOCKED, UNLOCKED }

    private final boolean chaosProfile;
    private final boolean sharedJvm;
    private final long unlockNanos;
    private final LongSupplier clock;

    private boolean unlocked;
    private long unlockedUntil;

    @Autowired
    public ChaosGate(ChaosProperties properties, Environment environment, RuntimeEnvironment runtime) {
        this(Arrays.asList(environment.getActiveProfiles()).contains("chaos"), runtime.isSharedJvm(),
                properties.getUnlockMinutes(), System::nanoTime);
    }

    ChaosGate(boolean chaosProfile, boolean sharedJvm, int unlockMinutes, LongSupplier clock) {
        if (unlockMinutes < 1) {
            throw new IllegalArgumentException("chaos.unlock-minutes는 1 이상이어야 합니다");
        }
        this.chaosProfile = chaosProfile;
        this.sharedJvm = sharedJvm;
        this.unlockNanos = TimeUnit.MINUTES.toNanos(unlockMinutes);
        this.clock = clock;
    }

    public synchronized Mode mode() {
        if (!chaosProfile) {
            return Mode.SAFE;
        }
        return unlocked && unlockedUntil - clock.getAsLong() > 0 ? Mode.UNLOCKED : Mode.LOCKED;
    }

    /** 이미 풀려 있으면 시간을 처음부터 다시 센다. */
    public synchronized void unlock() {
        if (!chaosProfile) {
            throw disabled();
        }
        unlocked = true;
        unlockedUntil = clock.getAsLong() + unlockNanos;
    }

    public synchronized void lock() {
        unlocked = false;
    }

    /** 시간이 지나 잠겨야 하면 잠그고 true를 돌려준다. 한 번 만료될 때 한 번만 true다. */
    public synchronized boolean expire() {
        if (unlocked && mode() == Mode.LOCKED) {
            unlocked = false;
            return true;
        }
        return false;
    }

    /** 실행할 수 없으면 이유를 담은 예외, 가능하면 null. */
    public ChaosException denial(Scenario scenario) {
        if (scenario.getScope() == Scenario.Scope.JVM && sharedJvm) {
            return new ChaosException(409, "PREFLIGHT_BLOCKED",
                    "다른 앱과 JVM을 공유하는 환경이라 실행할 수 없습니다. 전용 JVM이면 chaos.exclusive-jvm을 설정하세요");
        }
        if (scenario.getRisk() == Scenario.Risk.HIGH) {
            Mode mode = mode();
            if (mode == Mode.SAFE) {
                return disabled();
            }
            if (mode == Mode.LOCKED) {
                return new ChaosException(403, "CHAOS_LOCKED", "잠겨 있습니다. 먼저 잠금을 해제하세요");
            }
        }
        return null;
    }

    public synchronized Map<String, Object> snapshot() {
        Mode mode = mode();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mode", mode);
        result.put("remainingSeconds", mode == Mode.UNLOCKED
                ? TimeUnit.NANOSECONDS.toSeconds(unlockedUntil - clock.getAsLong()) : null);
        return result;
    }

    private static ChaosException disabled() {
        return new ChaosException(403, "CHAOS_DISABLED", "안전 모드입니다. chaos 프로필로 실행해야 쓸 수 있습니다");
    }
}
