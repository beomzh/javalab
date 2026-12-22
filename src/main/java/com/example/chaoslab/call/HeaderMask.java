package com.example.chaoslab.call;

import java.util.Locale;

/** 비밀 값이 들어가는 헤더를 가린다. */
final class HeaderMask {

    static final String MASKED = "***";

    private HeaderMask() {
    }

    static boolean isSecret(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("authorization") || lower.contains("cookie") || lower.contains("token")
                || lower.contains("secret") || lower.contains("password") || lower.contains("api-key")
                || lower.contains("apikey") || lower.contains("signature");
    }

    static String value(String name, String value) {
        return isSecret(name) ? MASKED : value;
    }
}
