package com.example.javalab.platform;

import com.example.javalab.controller.ApiResponse;
import com.example.javalab.env.InstanceName;
import com.example.javalab.guard.Caller;
import com.example.javalab.guard.ChaosException;
import com.example.javalab.guard.OutboundGuard;
import com.example.javalab.guard.SelfAddress;
import com.example.javalab.guard.WebAccess;
import com.example.javalab.service.SessionCounter;
import com.example.javalab.util.JsonCodec;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;

/** 접근 규칙을 적용한다. 판단은 공통 코드인 WebAccess가 한다. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class AccessFilter extends OncePerRequestFilter {

    private final WebAccess access;
    private final OutboundGuard outbound;
    private final JsonCodec json;
    private final InstanceName instance;
    private final SessionCounter sessions;

    AccessFilter(WebAccess access, OutboundGuard outbound, JsonCodec json, InstanceName instance,
                 SessionCounter sessions) {
        this.access = access;
        this.outbound = outbound;
        this.json = json;
        this.instance = instance;
        this.sessions = sessions;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        response.setHeader("Content-Security-Policy", "frame-ancestors 'none'");
        if (instance.publicValue() != null) {
            response.setHeader(InstanceName.HEADER, instance.publicValue());
        }
        try {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            access.check(request.getMethod(), path, request::getHeader);
            // 공통 컨트롤러는 서블릿 타입을 쓰지 못하므로 속성으로 넘긴다
            request.setAttribute(Caller.PATH_ATTRIBUTE, path);
            request.setAttribute(Caller.QUERY_ATTRIBUTE, request.getQueryString());
            request.setAttribute(SelfAddress.ATTRIBUTE, new SelfAddress(
                    request.getLocalAddr(), request.getLocalPort(), request.getContextPath()));
            outbound.registerSelf(request.getLocalPort());
            HttpSession session = request.getSession(false);
            if (session != null) {
                sessions.seen(session.getId());
            }
        } catch (ChaosException e) {
            response.setStatus(e.getStatus());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(json.write(ApiResponse.error(e.getCode(), e.getMessage())));
            return;
        }
        Caller.set(Caller.of(request.getHeader(Caller.HEADER), request.getRemoteAddr()));
        try {
            chain.doFilter(request, response);
        } finally {
            Caller.set(null);
        }
    }
}
