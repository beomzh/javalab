package com.example.javalab.guard;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.function.UnaryOperator;

/**
 * 요청을 받아도 되는지 판단한다. 서비스 포트와 제어 포트가 같은 규칙을 쓴다.
 * 인증은 하지 않는다. 다른 웹사이트가 사용자의 브라우저를 통해 부르는 것만 막는다.
 */
public final class AccessPolicy {

    public static final String CLIENT_HEADER = "X-Chaos-Client";

    private final boolean exposed;

    public AccessPolicy(boolean exposed) {
        this.exposed = exposed;
    }

    /** 주소를 지정하지 않으면 모든 주소에서 받으므로 외부 공개다. */
    public static boolean isExposed(String bindAddress) {
        if (bindAddress == null || bindAddress.trim().isEmpty()) {
            return true;
        }
        try {
            return !InetAddress.getByName(bindAddress).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return true;
        }
    }

    public void check(String method, UnaryOperator<String> headers) {
        if (!exposed && !isLoopbackHost(headers.apply("Host"))) {
            // 외부 도메인을 127.0.0.1로 돌려 브라우저의 출처 검사를 피하는 공격(DNS rebinding)을 막는다
            throw new ChaosException(403, "HOST_NOT_ALLOWED", "localhost 주소로 접속해야 합니다");
        }
        // 다른 사이트의 페이지는 이 헤더를 붙일 수 없다
        if (!"GET".equals(method) && !"HEAD".equals(method) && headers.apply(CLIENT_HEADER) == null) {
            throw new ChaosException(403, "CLIENT_HEADER_REQUIRED", CLIENT_HEADER + " 헤더가 필요합니다");
        }
    }

    private static boolean isLoopbackHost(String host) {
        return host != null && host.matches("(?i)(localhost|127\\.0\\.0\\.1|\\[::1])(:\\d{1,5})?");
    }
}
