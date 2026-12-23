package com.example.javalab.guard;

import com.example.javalab.env.RuntimeEnvironment;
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
            "", "/", "/index.html", "/app.js", "/net.js", "/fault.js", "/ha.js",
            "/home.js", "/style.css", "/favicon.ico"));

    private static final Pattern HOOK = Pattern.compile("/hook/[A-Za-z0-9_-]{1,40}(/.*)?");
    private static final Pattern AMBIGUOUS =
            Pattern.compile("\\.\\.|;|//|\\\\|%(2e|2f|5c|3b|25)", Pattern.CASE_INSENSITIVE);

    private final AccessPolicy policy;
    private final boolean exposed;

    public WebAccess(Environment environment, RuntimeEnvironment runtime) {
        // 외장 WAS의 포트는 앱이 정할 수 없으므로 외부에 열려 있다고 본다
        this.exposed = runtime.isExternalWas()
                || AccessPolicy.isExposed(environment.getProperty("server.address"));
        this.policy = new AccessPolicy(exposed);
        // 토큰을 쓰던 0.2.0 이전 설정이 그대로 있으면 보호받는다고 오해할 수 있다
        if (environment.getProperty("chaos.token") != null) {
            log.warn("chaos.token은 더 이상 쓰지 않습니다. 주소를 아는 사람은 누구나 이 앱을 쓸 수 있습니다");
        }
    }

    public AccessPolicy policy() {
        return policy;
    }

    public void check(String method, String path, UnaryOperator<String> headers) {
        if ("GET".equals(method) && isPublic(path)) {
            return;
        }
        if (isHook(path)) {
            return;
        }
        policy.check(method, headers);
    }

    public static boolean isPublic(String path) {
        return PUBLIC_PATHS.contains(path);
    }

    /** 호출 수신 경로는 외부 시스템이 부르므로 X-Chaos-Client 헤더를 요구하지 않는다. */
    static boolean isHook(String path) {
        // path는 WAS가 정리하기 전의 원문이다. /hook/../api처럼 다른 경로로 해석될 수 있으면 예외로 두지 않는다.
        return HOOK.matcher(path).matches() && !AMBIGUOUS.matcher(path).find();
    }

    public boolean isExposed() {
        return exposed;
    }
}
