package com.example.chaoslab.platform;

import com.example.chaoslab.env.ServerInfo;
import org.springframework.stereotype.Component;

import javax.servlet.ServletContext;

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
        return "javax " + context.getMajorVersion() + "." + context.getMinorVersion();
    }

    @Override
    public String contextPath() {
        return context.getContextPath();
    }
}
