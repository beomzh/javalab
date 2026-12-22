package com.example.chaoslab.guard;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.UnaryOperator;

/**
 * 요청을 받아도 되는지 판단한다. 서비스 포트와 제어 포트가 같은 규칙을 쓴다.
 * 이 PC에서만 접근할 수 있으면 토큰 없이도 쓰고, 외부에 열려 있으면 토큰이 반드시 있어야 한다.
 */
public final class AccessPolicy {

    public static final String TOKEN_HEADER = "X-Chaos-Token";
    public static final String CLIENT_HEADER = "X-Chaos-Client";
    public static final int MIN_TOKEN_LENGTH = 16;

    private final byte[] token;
    private final boolean exposed;

    public AccessPolicy(String token, boolean exposed) {
        // 짧은 토큰은 추측할 수 있어 설정하지 않은 것으로 본다. 토큰 없이 열리는 일은 없도록 외부 공개로 취급한다.
        boolean blank = token == null || token.trim().isEmpty();
        boolean valid = !blank && token.length() >= MIN_TOKEN_LENGTH;
        this.token = valid ? token.getBytes(StandardCharsets.UTF_8) : null;
        this.exposed = exposed || (!blank && !valid);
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

    public boolean isTokenRequired() {
        return token != null || exposed;
    }

    public boolean isUsable() {
        return token != null || !exposed;
    }

    public void check(String method, UnaryOperator<String> headers) {
        if (token != null) {
            String given = headers.apply(TOKEN_HEADER);
            if (given == null || !MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8))) {
                throw new ChaosException(401, "UNAUTHORIZED", "토큰이 없거나 맞지 않습니다");
            }
        } else if (exposed) {
            throw new ChaosException(401, "TOKEN_NOT_CONFIGURED", "외부에서 접근할 수 있는 환경입니다. 서버에 chaos.token을 "
                    + MIN_TOKEN_LENGTH + "자 이상으로 설정해야 쓸 수 있습니다");
        } else if (!isLoopbackHost(headers.apply("Host"))) {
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
