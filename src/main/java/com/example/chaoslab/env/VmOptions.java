package com.example.chaoslab.env;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;

/** 장애 결과를 바꾸는 JVM 옵션. HotSpot이 아니면 알 수 없으므로 꺼진 것으로 본다. */
public final class VmOptions {

    private VmOptions() {
    }

    public static boolean isOn(String name) {
        return "true".equals(value(name));
    }

    /** 한도가 없으면 null. */
    public static Long metaspaceMax() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if ("Metaspace".equals(pool.getName())) {
                long max = pool.getUsage().getMax();
                return max < 0 ? null : max;
            }
        }
        return null;
    }

    /** 옵션을 주지 않으면 힙 최대 크기와 같다. */
    public static long directMax() {
        String value = value("MaxDirectMemorySize");
        long parsed = value != null && value.matches("\\d{1,18}") ? Long.parseLong(value) : 0;
        return parsed > 0 ? parsed : Runtime.getRuntime().maxMemory();
    }

    private static String value(String name) {
        try {
            HotSpotDiagnosticMXBean bean = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            return bean == null ? null : bean.getVMOption(name).getValue();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
