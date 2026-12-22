package com.example.chaoslab.env;

import java.util.ArrayList;
import java.util.List;

/** JVM 옵션을 화면에 보여줄 수 있는 형태로 바꾼다. */
final class JvmArguments {

    private JvmArguments() {
    }

    /**
     * -X 계열만 값을 그대로 보여준다. -D와 에이전트 옵션에는 비밀번호나 라이선스 키가 들어갈 수 있고,
     * 공용 WAS에서는 다른 앱의 값까지 보이므로 이름만 남긴다.
     */
    static List<String> mask(List<String> arguments) {
        List<String> result = new ArrayList<>();
        for (String argument : arguments) {
            if (argument.startsWith("-X") && !argument.startsWith("-Xrun")) {
                result.add(argument);
                continue;
            }
            int end = argument.indexOf('=');
            result.add(end < 0 ? argument : argument.substring(0, end) + "=***");
        }
        return result;
    }
}
