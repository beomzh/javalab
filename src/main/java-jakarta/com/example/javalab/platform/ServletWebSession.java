package com.example.javalab.platform;

import com.example.javalab.service.WebSession;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

@Component
class ServletWebSession implements WebSession {

    /** 호출할 때마다 현재 요청을 가리키는 프록시. */
    private final HttpServletRequest request;

    ServletWebSession(HttpServletRequest request) {
        this.request = request;
    }

    @Override
    public String id() {
        HttpSession session = request.getSession(false);
        return session == null ? null : session.getId();
    }

    @Override
    public String requestedId() {
        return request.getRequestedSessionId();
    }

    @Override
    public Object get(String name) {
        HttpSession session = request.getSession(false);
        return session == null ? null : session.getAttribute(name);
    }

    @Override
    public void set(String name, Object value) {
        request.getSession().setAttribute(name, value);
    }

    @Override
    public void invalidate() {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
