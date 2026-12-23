package com.example.javalab.guard;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AccessPolicyTest {

    @Test
    void localAccessChecksHost() {
        AccessPolicy policy = new AccessPolicy(false);
        assertThat(code(policy, "GET", "Host", "localhost:8080")).isNull();
        assertThat(code(policy, "GET", "Host", "[::1]:8080")).isNull();
        assertThat(code(policy, "GET", "Host", "evil.example:8080")).isEqualTo("HOST_NOT_ALLOWED");
        assertThat(code(policy, "GET", "Host", "localhost.evil.example")).isEqualTo("HOST_NOT_ALLOWED");
        assertThat(code(policy, "GET")).isEqualTo("HOST_NOT_ALLOWED");
    }

    @Test
    void changesNeedClientHeader() {
        AccessPolicy policy = new AccessPolicy(false);
        assertThat(code(policy, "POST", "Host", "localhost")).isEqualTo("CLIENT_HEADER_REQUIRED");
        assertThat(code(policy, "POST", "Host", "localhost", AccessPolicy.CLIENT_HEADER, "x")).isNull();
    }

    @Test
    void exposedServerAcceptsAnyHostButStillNeedsClientHeader() {
        AccessPolicy policy = new AccessPolicy(true);
        assertThat(code(policy, "GET", "Host", "was.example:8080")).isNull();
        assertThat(code(policy, "POST", "Host", "was.example:8080")).isEqualTo("CLIENT_HEADER_REQUIRED");
    }

    @Test
    void detectsExposedAddress() {
        assertThat(AccessPolicy.isExposed("127.0.0.1")).isFalse();
        assertThat(AccessPolicy.isExposed("0.0.0.0")).isTrue();
        assertThat(AccessPolicy.isExposed(null)).isTrue();
    }

    @Test
    void callerNameIsDecodedAndCleaned() {
        assertThat(Caller.of("%ED%99%8D%EA%B8%B8%EB%8F%99", "1").getOperator()).isEqualTo("홍길동");
        assertThat(Caller.of("a%0Ab", "1").getOperator()).isEqualTo("ab");
        assertThatCode(() -> Caller.of("100%", "1")).doesNotThrowAnyException();
    }

    private static String code(AccessPolicy policy, String method, String... headers) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < headers.length; i += 2) {
            map.put(headers[i], headers[i + 1]);
        }
        try {
            policy.check(method, map::get);
            return null;
        } catch (ChaosException e) {
            return e.getCode();
        }
    }
}
