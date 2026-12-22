package com.example.chaoslab.call;

import java.util.ArrayList;
import java.util.List;

/** 채널이 돌려줄 응답. sequence를 차례로 쓰고 마지막 항목을 계속 반복한다. */
public class HookRule {

    public List<Step> sequence = new ArrayList<>();
    public Callback callback;

    public static class Step {
        public int status = 200;
        public int times = 1;
        public int delayMs;
        public String body;
        public String contentType = "application/json";
    }

    /** 응답한 뒤 등록된 HTTP 대상으로 보내는 비동기 호출. */
    public static class Callback {
        public String targetId;
        public int afterMs;
        public String method = "POST";
        public String body;
    }
}
