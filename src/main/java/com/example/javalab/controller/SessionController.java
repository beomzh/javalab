package com.example.javalab.controller;

import com.example.javalab.env.InstanceName;
import com.example.javalab.guard.ChaosException;
import com.example.javalab.service.WebSession;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** 이중화한 WAS에서 서버가 바뀌어도 세션이 유지되는지 확인한다. */
@RestController
@RequestMapping("/api/web/session")
public class SessionController {

    public enum State {
        NONE, KEPT,
        /** 이 서버에 세션이 없다. */
        LOST,
        /** 세션은 복제됐지만 값이 없다. 비동기 복제에서 값이 세션보다 먼저 도착하면 생긴다. */
        VALUE_LOST
    }

    public static class SaveRequest {
        public String value;
    }

    private static final int MAX_LENGTH = 200;
    private static final String VALUE = "javalab.value";
    private static final String SAVED_BY = "javalab.savedBy";
    private static final String SAVED_AT = "javalab.savedAt";
    private static final String READS = "javalab.reads";

    private final WebSession session;
    private final InstanceName instance;

    public SessionController(WebSession session, InstanceName instance) {
        this.session = session;
        this.instance = instance;
    }

    /** 세션을 잃었을 때 새로 만들지 않는다. 만들면 쿠키가 바뀌어 원래 서버로 돌아가도 찾을 수 없다. */
    @GetMapping
    public Map<String, Object> check() {
        if (session.get(SAVED_BY) != null) {
            // 읽을 때도 값을 바꿔, 처음 저장한 뒤의 변경까지 복제되는지 볼 수 있게 한다
            Object reads = session.get(READS);
            session.set(READS, reads instanceof Integer ? (Integer) reads + 1 : 1);
        }
        return ApiResponse.ok(describe());
    }

    @PostMapping
    public Map<String, Object> save(@RequestBody SaveRequest request) {
        String value = request.value == null ? "" : request.value;
        if (value.length() > MAX_LENGTH) {
            throw new ChaosException(400, "LIMIT_EXCEEDED", "값은 " + MAX_LENGTH + "자까지입니다");
        }
        // 세션 복제가 되려면 직렬화할 수 있는 값만 넣어야 한다
        session.set(VALUE, value);
        session.set(SAVED_BY, instance.value());
        session.set(SAVED_AT, Instant.now().toString());
        session.set(READS, 0);
        return ApiResponse.ok(describe());
    }

    @DeleteMapping
    public Map<String, Object> remove() {
        session.invalidate();
        return ApiResponse.ok(null);
    }

    private Map<String, Object> describe() {
        String id = session.id();
        boolean kept = session.get(SAVED_BY) != null;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("instance", instance.value());
        data.put("state", kept ? State.KEPT : id != null ? State.VALUE_LOST : session.requestedId() == null ? State.NONE : State.LOST);
        data.put("sessionId", id);
        data.put("requestedSessionId", session.requestedId());
        data.put("value", session.get(VALUE));
        data.put("savedBy", session.get(SAVED_BY));
        data.put("savedAt", session.get(SAVED_AT));
        data.put("reads", session.get(READS));
        return data;
    }
}
