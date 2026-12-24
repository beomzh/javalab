package com.example.javalab.guard;

import com.example.javalab.conn.Target;
import org.junit.jupiter.api.Test;

import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

class OutboundGuardTest {

    private final OutboundGuard open = guard(false);
    private final OutboundGuard exposed = guard(true, "10.0.0.5:5432", "10.0.0.6", "169.254.169.254", "*.corp.invalid");

    private static OutboundGuard guard(boolean exposed, String... hosts) {
        return new OutboundGuard(Arrays.asList(hosts), Collections.emptyList(), exposed);
    }

    @Test
    void allowsAnyAddressWhenNothingIsListed() {
        for (OutboundGuard guard : Arrays.asList(open, guard(true), guard(true, " "))) {
            assertThat(result(guard, "10.0.0.7", 80)).isEqualTo("OK");
            assertThat(result(guard, "127.0.0.1", 3306)).isEqualTo("OK");
            assertThat(result(guard, "db.corp.invalid", 1521)).isEqualTo("DNS");
        }
    }

    @Test
    void allowsOnlyListedHostAndPort() {
        assertThat(result(exposed, "10.0.0.5", 5432)).isEqualTo("OK");
        assertThat(result(exposed, "10.0.0.5", 22)).isEqualTo("DENIED");
        assertThat(result(exposed, "10.0.0.6", 22)).isEqualTo("OK");
        assertThat(result(exposed, "10.0.0.7", 80)).isEqualTo("DENIED");
        // 허용된 이름만 DNS를 조회한다
        assertThat(result(exposed, "a.corp.invalid", 80)).isEqualTo("DNS");
        assertThat(result(exposed, "corp.invalid.evil.invalid", 80)).isEqualTo("DENIED");
        assertThat(result(exposed, "evilcorp.invalid", 80)).isEqualTo("DENIED");
    }

    @Test
    void neverAllowsMetadataAddresses() {
        for (String host : Arrays.asList("169.254.169.254", "[fe80::1]", "0.0.0.0", "[::]", "100.100.100.200",
                "[::ffff:169.254.169.254]", "224.0.0.1")) {
            assertThat(result(open, host, 80)).as(host).isEqualTo("DENIED");
            assertThat(result(guard(true), host, 80)).as(host).isEqualTo("DENIED");
            assertThat(result(guard(true, host), host, 80)).as(host).isEqualTo("DENIED");
        }
    }

    @Test
    void loopbackIsLimitedToOwnPortsWhenExposed() {
        assertThat(result(guard(false, "10.0.0.6"), "localhost", 3306)).isEqualTo("OK");
        assertThat(result(exposed, "127.0.0.1", 3306)).isEqualTo("DENIED");
        exposed.registerSelf(8080);
        assertThat(result(exposed, "127.0.0.1", 8080)).isEqualTo("OK");
        assertThat(result(exposed, "localhost", 3306)).isEqualTo("DENIED");
        exposed.unregisterSelf(8080);
        assertThat(result(exposed, "127.0.0.1", 8080)).isEqualTo("DENIED");
    }

    @Test
    void allowsTargetsFromConfiguration() {
        Target target = new Target();
        target.setId("api");
        target.setType(Target.Type.HTTP);
        target.setUrl("https://10.1.1.1/health");
        OutboundGuard guard = new OutboundGuard(Collections.singletonList("10.0.0.6"), Collections.singletonList(target), true);
        assertThat(result(guard, "10.1.1.1", 443)).isEqualTo("OK");
        assertThat(result(guard, "10.1.1.1", 80)).isEqualTo("DENIED");
    }

    @Test
    void hookExceptionDoesNotReachOtherPaths() {
        assertThat(WebAccess.isHook("/hook/pay")).isTrue();
        assertThat(WebAccess.isHook("/hook/pay/a/b.c")).isTrue();
        for (String path : Arrays.asList("/hook", "/hook/", "/hook/../api/jobs", "/hook/a/../../api/jobs",
                "/hook/a/%2e%2e/%2e%2e/api/jobs", "/hook/a/..;/..;/api/jobs", "/hook/a;x=1", "/hook/a//b",
                "/hook/a%2f..%2fapi", "/hook/a/%252e%252e/api", "/hooks/a", "/api/hook/a/requests")) {
            assertThat(WebAccess.isHook(path)).as(path).isFalse();
        }
    }

    private static String result(OutboundGuard guard, String host, int port) {
        try {
            guard.resolve(host, port);
            return "OK";
        } catch (ChaosException e) {
            return "DENIED";
        } catch (UnknownHostException e) {
            return "DNS";
        }
    }
}
