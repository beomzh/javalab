package com.example.javalab.guard;

import com.example.javalab.env.RuntimeEnvironment;
import com.example.javalab.env.VmOptions;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** 실행하기 전에 환경을 확인한다. 의도한 장애 대신 더 큰 피해가 나거나 멈출 수 없으면 막는다. */
@Component
public class Preflight {

    public enum Status { READY, LIMITED, BLOCKED }

    public static final class Result {
        private static final Result OK = new Result(Status.READY, null);
        private final Status status;
        private final String reason;

        private Result(Status status, String reason) {
            this.status = status;
            this.reason = reason;
        }

        public Status getStatus() {
            return status;
        }

        public String getReason() {
            return reason;
        }
    }

    private static final long MB = 1024 * 1024;

    private final ChaosGate gate;
    private final Limits limits;
    private final RuntimeEnvironment runtime;
    private final Path home;
    private volatile boolean controlAvailable;

    public Preflight(ChaosGate gate, Limits limits, RuntimeEnvironment runtime, ChaosProperties properties) {
        this.gate = gate;
        this.limits = limits;
        this.runtime = runtime;
        this.home = properties.homePath();
    }

    public void setControlAvailable(boolean controlAvailable) {
        this.controlAvailable = controlAvailable;
    }

    /** 실행할 수 없으면 이유를 담은 예외, 가능하면 null. */
    public ChaosException denial(Scenario scenario) {
        ChaosException denial = gate.denial(scenario);
        if (denial != null) {
            return denial;
        }
        Result result = environment(scenario);
        return result.status == Status.BLOCKED
                ? new ChaosException(409, "PREFLIGHT_BLOCKED", result.reason) : null;
    }

    public Result check(Scenario scenario) {
        ChaosException denial = gate.denial(scenario);
        if (denial != null) {
            return blocked(denial.getMessage());
        }
        if (scenario == Scenario.THREAD_STARVE && !controlAvailable) {
            // 시작할 때 포트를 정하면 되므로 막지 않는다
            return limited("제어 포트가 열려 있지 않습니다. 시작할 때 비어 있는 제어 포트를 정하세요");
        }
        return environment(scenario);
    }

    private Result environment(Scenario scenario) {
        if (scenario == Scenario.HEAP) {
            return heap();
        }
        if (scenario == Scenario.METASPACE) {
            return VmOptions.metaspaceMax() == null
                    ? limited("MaxMetaspaceSize가 없어 OutOfMemoryError는 나지 않고, 정한 클래스 수까지 서버 메모리를 씁니다. 10만 개면 1GB쯤입니다")
                    : exitOnOom();
        }
        if (scenario == Scenario.DIRECT) {
            return direct();
        }
        if (scenario == Scenario.GC) {
            return VmOptions.isOn("DisableExplicitGC")
                    ? limited("DisableExplicitGC가 켜져 있어 GC 요청이 무시됩니다") : Result.OK;
        }
        if (scenario == Scenario.THREAD_STARVE && !controlAvailable) {
            return blocked("제어 포트가 열려 있지 않아 WAS 스레드가 막히면 중지할 수 없습니다. controlPort로 비어 있는 포트를 정하세요");
        }
        if (scenario == Scenario.THREAD_CREATE && runtime.pidsLimit() == null) {
            return limited("프로세스 수 제한이 없는 환경이라 서버 전체에 영향을 줄 수 있습니다. 상한까지만 만듭니다");
        }
        if (scenario == Scenario.DEADLOCK_SYNCHRONIZED) {
            return limited("한번 실행하면 앱을 재시작해야 풀립니다");
        }
        if (scenario == Scenario.DISK_FILL) {
            long free = freeMb();
            long reserve = limits.get(Limits.Key.DISK_MIN_FREE_MB);
            return free <= reserve ? blocked("디스크 여유 공간이 " + free + "MB라 실행할 수 없습니다. "
                    + reserve + "MB는 남겨 둡니다") : Result.OK;
        }
        return Result.OK;
    }

    private Result heap() {
        Long container = runtime.memoryLimit();
        long max = Runtime.getRuntime().maxMemory();
        if (container != null && max >= container) {
            return limited("힙 한도가 컨테이너 메모리보다 커서 OutOfMemoryError 전에 컨테이너가 강제 종료될 수 있습니다");
        }
        Result exit = exitOnOom();
        if (exit.status != Status.READY) {
            return exit;
        }
        return max / MB > limits.get(Limits.Key.HEAP_MB)
                ? limited("힙이 상한보다 커서 OutOfMemoryError까지 가지 않을 수 있습니다. 힙 " + max / MB + "MB, 상한 "
                + limits.get(Limits.Key.HEAP_MB) + "MB") : Result.OK;
    }

    private Result direct() {
        Long container = runtime.memoryLimit();
        long max = VmOptions.directMax();
        if (container != null && max + Runtime.getRuntime().totalMemory() >= container) {
            return limited("Direct 메모리 한도가 컨테이너의 여유 메모리보다 커서 컨테이너가 강제 종료될 수 있습니다");
        }
        return VmOptions.isOn("DisableExplicitGC")
                ? limited("DisableExplicitGC가 켜져 있어 중지해도 메모리가 늦게 풀립니다") : exitOnOom();
    }

    private static Result exitOnOom() {
        return VmOptions.isOn("ExitOnOutOfMemoryError") || VmOptions.isOn("CrashOnOutOfMemoryError")
                ? limited("OutOfMemoryError가 나면 앱이 종료되는 옵션이 켜져 있습니다") : Result.OK;
    }

    /** chaos.home이 아직 없으면 있는 상위 폴더를 기준으로 본다. */
    public long freeMb() {
        Path path = home;
        while (path != null && !Files.exists(path)) {
            path = path.getParent();
        }
        try {
            return path == null ? 0 : Files.getFileStore(path).getUsableSpace() / MB;
        } catch (IOException e) {
            return 0;
        }
    }

    private static Result limited(String reason) {
        return new Result(Status.LIMITED, reason);
    }

    private static Result blocked(String reason) {
        return new Result(Status.BLOCKED, reason);
    }
}
