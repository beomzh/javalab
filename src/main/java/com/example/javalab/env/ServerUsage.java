package com.example.javalab.env;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 서버의 주소와 지금의 CPU, 메모리 사용량. 알 수 없는 값은 null. */
@Component
public class ServerUsage {

    private static final Logger log = LoggerFactory.getLogger(ServerUsage.class);
    private static final Path MEMINFO = Paths.get("/proc/meminfo");
    private static final long SAMPLE_NANOS = TimeUnit.SECONDS.toNanos(1);

    private Double processCpu;
    private Double systemCpu;
    private long sampledAt;
    private boolean sampled;

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("addresses", addresses());
        sampleCpu(result);
        Map<String, Long> memory = systemMemory();
        result.put("memoryUsed", memory == null ? null : memory.get("MemTotal") - memory.get("MemAvailable"));
        result.put("memoryTotal", memory == null ? null : memory.get("MemTotal"));
        result.put("uptimeSeconds", TimeUnit.MILLISECONDS.toSeconds(ManagementFactory.getRuntimeMXBean().getUptime()));
        return result;
    }

    /** JVM은 지난 조회 뒤의 평균을 준다. 여러 화면이 잇달아 물으면 구간이 너무 짧아져 값이 튀므로 1초는 그대로 쓴다. */
    private synchronized void sampleCpu(Map<String, Object> result) {
        long now = System.nanoTime();
        if (!sampled || now - sampledAt >= SAMPLE_NANOS) {
            OperatingSystemMXBean bean = ManagementFactory.getOperatingSystemMXBean();
            if (bean instanceof com.sun.management.OperatingSystemMXBean) {
                processCpu = percent(((com.sun.management.OperatingSystemMXBean) bean).getProcessCpuLoad());
                systemCpu = percent(systemLoad((com.sun.management.OperatingSystemMXBean) bean));
            }
            sampledAt = now;
            sampled = true;
        }
        result.put("processCpu", processCpu);
        result.put("systemCpu", systemCpu);
    }

    /** 새 이름(getCpuLoad)은 Java 14부터라 Java 8에서도 되는 이름을 쓴다. */
    @SuppressWarnings("deprecation")
    private static double systemLoad(com.sun.management.OperatingSystemMXBean bean) {
        return bean.getSystemCpuLoad();
    }

    private static Double percent(double load) {
        return load >= 0 ? Math.round(load * 1000) / 10.0 : null;
    }

    /** 캐시로 쓰는 메모리는 비워 쓸 수 있으므로 MemAvailable로 센다. 리눅스에서만 알 수 있다. */
    static Map<String, Long> systemMemory() {
        if (!Files.isReadable(MEMINFO)) {
            return null;
        }
        Map<String, Long> values = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(MEMINFO)) {
                String[] parts = line.split("[:\\s]+");
                if (parts.length > 1 && ("MemTotal".equals(parts[0]) || "MemAvailable".equals(parts[0]))) {
                    values.put(parts[0], Long.parseLong(parts[1]) * 1024);
                }
            }
        } catch (IOException | NumberFormatException e) {
            log.debug("{}를 읽지 못했습니다", MEMINFO, e);
            return null;
        }
        return values.size() == 2 ? values : null;
    }

    /** 루프백을 뺀 이 서버의 주소. IPv4가 있으면 IPv4만 보여준다. */
    private static List<String> addresses() {
        List<String> v4 = new ArrayList<>();
        List<String> v6 = new ArrayList<>();
        try {
            for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(network.getInetAddresses())) {
                    if (address.isLinkLocalAddress()) {
                        continue;
                    }
                    (address instanceof Inet4Address ? v4 : v6).add(address.getHostAddress().replaceAll("%.*", ""));
                }
            }
        } catch (SocketException e) {
            log.debug("서버 주소를 읽지 못했습니다", e);
        }
        return v4.isEmpty() ? v6 : v4;
    }
}
