package com.example.chaoslab.guard;

import com.example.chaoslab.env.RuntimeEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.UnaryOperator;

/** 서비스 포트의 접근 규칙. 화면 파일만 열어 두고 나머지는 모두 검사한다. */
@Component
public class WebAccess {

    private static final Logger log = LoggerFactory.getLogger(WebAccess.class);
    private static final Set<String> PUBLIC_PATHS = new HashSet<>(Arrays.asList(
            "", "/", "/index.html", "/app.js", "/style.css", "/favicon.ico"));

    private final AccessPolicy policy;

    public WebAccess(ChaosProperties properties, Environment environment, RuntimeEnvironment runtime) {
        // 외장 WAS의 포트는 앱이 정할 수 없으므로 외부에 열려 있다고 본다
        boolean exposed = runtime.isExternalWas()
                || AccessPolicy.isExposed(environment.getProperty("server.address"));
        this.policy = new AccessPolicy(properties.getToken(), exposed);
        if (!policy.isUsable()) {
            log.error("chaos.token이 없거나 {}자보다 짧아 모든 API를 거부합니다", AccessPolicy.MIN_TOKEN_LENGTH);
        }
    }

    public AccessPolicy policy() {
        return policy;
    }

    public void check(String method, String path, UnaryOperator<String> headers) {
        if ("GET".equals(method) && PUBLIC_PATHS.contains(path)) {
            return;
        }
        policy.check(method, headers);
    }
}
