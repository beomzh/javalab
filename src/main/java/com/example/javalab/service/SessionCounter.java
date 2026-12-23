package com.example.javalab.service;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** 이 서버가 갖고 있는 이 앱의 세션 수. 브라우저 하나가 세션 하나다. */
@Component
public class SessionCounter {

    private static final int RECENT_MINUTES = 5;

    /** 세션 ID와 마지막으로 쓴 시각(nanoTime). */
    private final Map<String, Long> sessions = new ConcurrentHashMap<>();

    /** WAS가 재시작하며 되살린 세션은 생성 알림이 없으므로 요청이 올 때도 부른다. */
    public void seen(String id) {
        sessions.put(id, System.nanoTime());
    }

    public void removed(String id) {
        sessions.remove(id);
    }

    public Map<String, Object> snapshot() {
        long since = System.nanoTime() - TimeUnit.MINUTES.toNanos(RECENT_MINUTES);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", sessions.size());
        result.put("recent", sessions.values().stream().filter(used -> used - since > 0).count());
        result.put("recentMinutes", RECENT_MINUTES);
        return result;
    }
}
