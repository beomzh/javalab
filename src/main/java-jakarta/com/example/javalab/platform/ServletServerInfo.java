package com.example.javalab.platform;

import com.example.javalab.env.ServerInfo;
import org.springframework.stereotype.Component;

import jakarta.servlet.ServletContext;

@Component
class ServletServerInfo implements ServerInfo {

    private final ServletContext context;

    ServletServerInfo(ServletContext context) {
        this.context = context;
    }

    @Override
    public String name() {
        return context.getServerInfo();
    }

    @Override
    public String servletVersion() {
        return "jakarta " + context.getMajorVersion() + "." + context.getMinorVersion();
    }

    @Override
    public String contextPath() {
        return context.getContextPath();
    }
}
