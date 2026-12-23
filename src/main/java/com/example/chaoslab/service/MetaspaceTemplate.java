package com.example.chaoslab.service;

/** Metaspace를 채우려고 여러 번 정의하는 클래스. 다른 앱 클래스를 참조하면 안 된다. */
@SuppressWarnings("unused")
class MetaspaceTemplate {

    private String first;
    private String second;
    private long third;

    String first() {
        return first;
    }

    String second() {
        return second;
    }

    long sum(long a, long b, long c) {
        third = a * 31 + b * 17 + c;
        return third;
    }

    String join(String a, String b) {
        StringBuilder text = new StringBuilder(a);
        for (int i = 0; i < 3; i++) {
            text.append(b).append(i);
        }
        return text.toString();
    }
}
