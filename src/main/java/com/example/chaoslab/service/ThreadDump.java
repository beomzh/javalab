package com.example.chaoslab.service;

import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** jstack과 비슷한 형식의 스레드 덤프와 데드락 탐지. */
public final class ThreadDump {

    private ThreadDump() {
    }

    public static Map<String, Object> take() {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        long[] deadlockedIds = bean.findDeadlockedThreads();
        List<String> deadlocked = new ArrayList<>();
        if (deadlockedIds != null) {
            for (ThreadInfo info : bean.getThreadInfo(deadlockedIds)) {
                if (info != null) {
                    deadlocked.add(info.getThreadName() + " → " + info.getLockOwnerName());
                }
            }
        }
        ThreadInfo[] threads = bean.dumpAllThreads(
                bean.isObjectMonitorUsageSupported(), bean.isSynchronizerUsageSupported());
        Map<String, Integer> states = new TreeMap<>();
        StringBuilder text = new StringBuilder();
        for (ThreadInfo info : threads) {
            states.merge(info.getThreadState().name(), 1, Integer::sum);
            append(text, info);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", threads.length);
        result.put("states", states);
        result.put("deadlocked", deadlocked);
        result.put("text", text.toString());
        return result;
    }

    private static void append(StringBuilder text, ThreadInfo info) {
        text.append('"').append(info.getThreadName()).append("\" #").append(info.getThreadId())
                .append("\n   java.lang.Thread.State: ").append(info.getThreadState()).append('\n');
        StackTraceElement[] stack = info.getStackTrace();
        for (int depth = 0; depth < stack.length; depth++) {
            text.append("\tat ").append(stack[depth]).append('\n');
            if (depth == 0 && info.getLockInfo() != null) {
                text.append("\t- waiting on ").append(info.getLockInfo());
                if (info.getLockOwnerName() != null) {
                    text.append(" owned by \"").append(info.getLockOwnerName()).append('"');
                }
                text.append('\n');
            }
            for (MonitorInfo monitor : info.getLockedMonitors()) {
                if (monitor.getLockedStackDepth() == depth) {
                    text.append("\t- locked ").append(monitor).append('\n');
                }
            }
        }
        for (LockInfo lock : info.getLockedSynchronizers()) {
            text.append("\t- holds ").append(lock).append('\n');
        }
        text.append('\n');
    }
}
