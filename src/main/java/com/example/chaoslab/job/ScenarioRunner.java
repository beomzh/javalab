package com.example.chaoslab.job;

import com.example.chaoslab.env.RuntimeEnvironment;
import com.example.chaoslab.guard.AuditLog;
import com.example.chaoslab.guard.Caller;
import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.ChaosGate;
import com.example.chaoslab.guard.Preflight;
import com.example.chaoslab.guard.Scenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** 시나리오를 실행하는 유일한 통로. 잠금 확인, 이력 기록, 실행을 순서대로 한다. */
@Component
public class ScenarioRunner {

    private static final Logger log = LoggerFactory.getLogger(ScenarioRunner.class);

    private final ChaosGate gate;
    private final Preflight preflight;
    private final AuditLog audit;
    private final JobRegistry jobs;

    public ScenarioRunner(ChaosGate gate, Preflight preflight, AuditLog audit, JobRegistry jobs,
                          RuntimeEnvironment runtime) {
        this.gate = gate;
        this.preflight = preflight;
        this.audit = audit;
        this.jobs = jobs;
        jobs.every(1, this::lockIfExpired);
        if (runtime.isExternalWas()) {
            jobs.every(TimeUnit.HOURS.toSeconds(24), () -> log.warn(
                    "배포한 지 24시간이 넘었습니다. 테스트가 끝났으면 이 앱을 내리세요"));
        }
    }

    /** 잠금과 겹치면 안 되므로 확인부터 시작까지 한 덩어리로 처리한다. */
    public synchronized Job start(Scenario scenario, Map<String, Object> params, long ttlSeconds, Job.Body body) {
        Caller caller = Caller.current();
        requireAllowed(scenario, caller);
        jobs.requireIdle(scenario.getId());
        String id = JobRegistry.newId(scenario.getId());
        audit.requireRecord("START", caller, scenario.getId(), id, params);
        try {
            return jobs.start(id, scenario.getId(), scenario.getTitle(), params, ttlSeconds, body,
                    job -> audit.record("END", caller, scenario.getId(), id, job.getState()));
        } catch (Throwable e) {
            audit.record("END", caller, scenario.getId(), id, "시작 실패: " + e);
            throw e;
        }
    }

    /** 바로 끝나는 작업. 확인과 이력은 Job과 똑같이 거친다. */
    public <T> T once(Scenario scenario, Supplier<T> action) {
        Caller caller = Caller.current();
        requireAllowed(scenario, caller);
        audit.requireRecord("START", caller, scenario.getId(), null, null);
        return action.get();
    }

    private void requireAllowed(Scenario scenario, Caller caller) {
        ChaosException denial = preflight.denial(scenario);
        if (denial != null) {
            audit.record("REJECTED", caller, scenario.getId(), null, denial.getCode());
            throw denial;
        }
    }

    /** 실행 중이면 멈춘다. 끝내지 못하면 예외를 던진다. */
    public void stopScenario(Scenario scenario) {
        for (Job job : jobs.running()) {
            if (job.getScenario().equals(scenario.getId())) {
                audit.record("STOP", Caller.current(), scenario.getId(), job.getId(), null);
                if (!jobs.stop(Collections.singletonList(job)).isEmpty()) {
                    throw new ChaosException(409, "STILL_RUNNING", "아직 멈추지 않았습니다: " + job.getId());
                }
            }
        }
    }

    public Job stop(String id) {
        Job job = jobs.get(id);
        jobs.stop(Collections.singletonList(job));
        audit.record("STOP", Caller.current(), job.getScenario(), id, null);
        return job;
    }

    /** 풀지 못한 항목은 성공으로 보고하지 않는다. */
    public Map<String, Object> stopAll(String reason) {
        List<Job> targets = jobs.running();
        List<Job> remaining = jobs.stop(targets);
        List<String> stopped = new ArrayList<>();
        List<String> failed = new ArrayList<>();
        for (Job job : targets) {
            (remaining.contains(job) ? failed : stopped).add(job.getId());
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stopped", stopped);
        result.put("remaining", failed);
        result.put("restartRequired", !failed.isEmpty());
        audit.record("STOP_ALL", Caller.current(), null, null, reason);
        return result;
    }

    public synchronized void unlock() {
        gate.unlock();
        audit.record("UNLOCK", Caller.current(), null, null, null);
    }

    public Map<String, Object> lock() {
        synchronized (this) {
            gate.lock();
            audit.record("LOCK", Caller.current(), null, null, null);
        }
        return stopAll("LOCK");
    }

    private void lockIfExpired() {
        synchronized (this) {
            if (!gate.expire()) {
                return;
            }
            audit.record("LOCK", Caller.SYSTEM, null, null, "시간 만료");
        }
        log.info("잠금 해제 시간이 끝나 다시 잠그고 실행 중인 Job을 멈춥니다");
        stopAll("LOCK");
    }
}
