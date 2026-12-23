package com.example.javalab.env;

/** 서블릿 컨테이너 정보. javax와 jakarta 구현이 따로 있다. */
public interface ServerInfo {

    String name();

    String servletVersion();

    String contextPath();
}
