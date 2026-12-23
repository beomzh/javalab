package com.example.chaoslab.guard;

import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** 응답 지연이 WAS 스레드를 다 쓰지 못하게 동시에 기다리는 수를 제한한다. */
@Component
public class DelayLimiter implements DisposableBean {

    private final Semaphore slots;
    private final CountDownLatch closed = new CountDownLatch(1);

    public DelayLimiter(Limits limits) {
        this.slots = new Semaphore(limits.get(Limits.Key.CONCURRENT_DELAYS));
    }

    /** 기다렸으면 true, 이미 너무 많이 기다리고 있으면 바로 false. */
    public boolean pause(long millis) throws InterruptedException {
        if (millis <= 0) {
            return true;
        }
        if (!slots.tryAcquire()) {
            return false;
        }
        try {
            closed.await(millis, TimeUnit.MILLISECONDS);
            return true;
        } finally {
            slots.release();
        }
    }

    /** 앱을 내릴 때 기다리던 응답을 바로 끝낸다. */
    @Override
    public void destroy() {
        closed.countDown();
    }
}
