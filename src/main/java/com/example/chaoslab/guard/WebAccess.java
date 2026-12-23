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
import java.util.regex.Pattern;

/** 서비스 포트의 접근 규칙. 화면 파일만 열어 두고 나머지는 모두 검사한다. */
@Component
public class WebAccess {

    private static final Logger log = LoggerFactory.getLogger(WebAccess.class);
    private static final Set<String> PUBLIC_PATHS = new HashSet<>(Arrays.asList(
            "", "/", "/index.html", "/app.js", "/net.js", "/fault.js", "/style.css", "/favicon.ico"));

    private static final Pattern HOOK = Pattern.compile("/hook/[A-Za-z0-9_-]{1,40}(/.*)?");
    private static final Pattern AMBIGUOUS =
            Pattern.compile("\\.\\.|;|//|\\\\|%(2e|2f|5c|3b|25)", Pattern.CASE_INSENSITIVE);

    private final AccessPolicy policy;
    private final boolean exposed;

    public WebAccess(ChaosProperties properties, Environment environment, RuntimeEnvironment runtime) {
        // 외장 WAS의 포트는 앱이 정할 수 없으므로 외부에 열려 있다고 본다
        this.exposed = runtime.isExternalWas()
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
        if (isHook(path)) {
            return;
        }
        policy.check(method, headers);
    }

    /** 호출 수신 경로는 외부 시스템이 부르므로 인증하지 않는다. */
    static boolean isHook(String path) {
        // path는 WAS가 정리하기 전의 원문이다. /hook/../api처럼 다른 경로로 해석될 수 있으면 예외로 두지 않는다.
        return HOOK.matcher(path).matches() && !AMBIGUOUS.matcher(path).find();
    }

    public boolean isExposed() {
        return exposed;
    }
}
