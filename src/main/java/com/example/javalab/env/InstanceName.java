package com.example.javalab.env;

import com.example.javalab.guard.ChaosProperties;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** 이중화한 서버를 구분하는 이름. 정하지 않으면 호스트 이름을 쓴다. */
@Component
public class InstanceName {

    public static final String HEADER = "X-Chaos-Instance";

    private final String value;
    private final boolean configured;

    public InstanceName(ChaosProperties properties) {
        String name = properties.getInstanceName() == null ? "" : properties.getInstanceName().trim();
        // 응답 헤더에 그대로 넣으므로 한글이나 공백은 받지 않는다
        if (!name.isEmpty() && !name.matches("[A-Za-z0-9._-]{1,64}")) {
            throw new IllegalStateException("chaos.instance-name은 영문, 숫자, '.', '_', '-'로 64자까지 쓸 수 있습니다: " + name);
        }
        this.configured = !name.isEmpty();
        this.value = configured ? name : hostName();
    }

    public String value() {
        return value;
    }

    /** 토큰 없는 요청에도 보여도 되는 이름. 직접 정하지 않은 호스트 이름은 내부 정보라 null. */
    public String publicValue() {
        return configured ? value : null;
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }
}
