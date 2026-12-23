package com.example.javalab.platform;

import com.example.javalab.service.SessionCounter;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionListener;

/** Spring Boot가 WAS에 등록한다. */
@Component
class SessionCountListener implements HttpSessionListener {

    private final SessionCounter counter;

    SessionCountListener(SessionCounter counter) {
        this.counter = counter;
    }

    @Override
    public void sessionCreated(HttpSessionEvent event) {
        counter.seen(event.getSession().getId());
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent event) {
        counter.removed(event.getSession().getId());
    }
}
