package com.example.javalab.env;

import com.example.javalab.util.JsonCodec;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.SpringBootVersion;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.RuntimeMXBean;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** 실행 환경을 감지한다. 바뀌지 않는 값은 시작할 때 한 번만 읽는다. */
@Component
public class RuntimeEnvironment {

    private static final Logger log = LoggerFactory.getLogger(RuntimeEnvironment.class);
    private static final String BUILD_INFO = "/META-INF/build-info.properties";

    private final Environment environment;
    private final ObjectProvider<DataSource> dataSources;
    private final JsonCodec json;
    private final Map<String, Object> fixed;

    public RuntimeEnvironment(Environment environment, ServerInfo server,
                              ObjectProvider<DataSource> dataSources, JsonCodec json, InstanceName instance) {
        this.environment = environment;
        this.dataSources = dataSources;
        this.json = json;
        this.fixed = detect(server, instance);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logEnvironment() {
        log.info("실행 환경: {}", json.write(fixed));
        if (isSharedJvm()) {
            log.warn("chaos.exclusive-jvm이 false라 JVM 전체에 영향을 주는 테스트를 막습니다.");
        }
    }

    public final boolean isExternalWas() {
        return deployment() == Deployment.EXTERNAL_WAS;
    }

    /** 다른 앱과 JVM을 나눠 쓴다고 설정했는지. 실험용 서버에 올리는 도구라 따로 정하지 않으면 전용으로 본다. */
    public final boolean isSharedJvm() {
        return isExternalWas()
                && !environment.getProperty("chaos.exclusive-jvm", Boolean.class, true);
    }

    /** 컨테이너 메모리 한도. 없으면 null. */
    public Long memoryLimit() {
        return (Long) ((Map<?, ?>) fixed.get("limits")).get("memoryLimitBytes");
    }

    public Long pidsLimit() {
        return (Long) ((Map<?, ?>) fixed.get("limits")).get("pidsLimit");
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>(fixed);
        result.put("memory", memory());
        result.put("threads", ManagementFactory.getThreadMXBean().getThreadCount());
        result.put("pool", pool());
        return result;
    }

    private Deployment deployment() {
        return Deployment.detect(environment.getProperty(Deployment.PROPERTY),
                System.getProperty("java.class.path"));
    }

    private Map<String, Object> detect(ServerInfo server, InstanceName instance) {
        RuntimeMXBean runtime = ManagementFactory.getRuntimeMXBean();
        Map<String, Object> result = new LinkedHashMap<>();

        Map<String, Object> java = new LinkedHashMap<>();
        java.put("version", System.getProperty("java.version"));
        java.put("vendor", System.getProperty("java.vendor"));
        java.put("vm", runtime.getVmName());
        List<String> collectors = new ArrayList<>();
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            collectors.add(gc.getName());
        }
        java.put("gc", collectors);
        java.put("arguments", JvmArguments.mask(runtime.getInputArguments()));
        result.put("java", java);

        Map<String, Object> os = new LinkedHashMap<>();
        os.put("name", System.getProperty("os.name"));
        os.put("version", System.getProperty("os.version"));
        os.put("arch", System.getProperty("os.arch"));
        os.put("processors", Runtime.getRuntime().availableProcessors());
        result.put("os", os);

        Map<String, Object> runtimeInfo = new LinkedHashMap<>();
        runtimeInfo.put("instance", instance.value());
        runtimeInfo.put("deployment", deployment());
        runtimeInfo.put("sharedJvm", isSharedJvm());
        runtimeInfo.put("server", server.name());
        runtimeInfo.put("servlet", server.servletVersion());
        runtimeInfo.put("contextPath", server.contextPath());
        runtimeInfo.put("springBoot", SpringBootVersion.getVersion());
        runtimeInfo.put("profiles", Arrays.asList(environment.getActiveProfiles()));
        result.put("runtime", runtimeInfo);

        result.put("limits", new ContainerLimits().read(System.getenv("KUBERNETES_SERVICE_HOST") != null));
        result.put("build", build());
        return result;
    }

    private static Map<String, Object> build() {
        Map<String, Object> result = new LinkedHashMap<>();
        Properties properties = new Properties();
        try (InputStream in = RuntimeEnvironment.class.getResourceAsStream(BUILD_INFO)) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            log.warn("빌드 정보를 읽지 못했습니다: {}", BUILD_INFO, e);
        }
        for (String key : Arrays.asList("version", "time", "tool", "packaging", "bootGeneration", "javaTarget")) {
            result.put(key, properties.getProperty("build." + key, "unknown"));
        }
        return result;
    }

    private static Map<String, Object> memory() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("heap", usage(ManagementFactory.getMemoryMXBean().getHeapMemoryUsage()));
        result.put("nonHeap", usage(ManagementFactory.getMemoryMXBean().getNonHeapMemoryUsage()));
        return result;
    }

    private static Map<String, Object> usage(MemoryUsage usage) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("used", usage.getUsed());
        result.put("committed", usage.getCommitted());
        result.put("max", usage.getMax() < 0 ? null : usage.getMax());
        return result;
    }

    private Map<String, Object> pool() {
        Map<String, Object> result = new LinkedHashMap<>();
        DataSource dataSource = dataSources.getIfAvailable();
        if (!(dataSource instanceof HikariDataSource)) {
            result.put("state", "UNAVAILABLE");
            return result;
        }
        // Hikari는 첫 연결 때 풀을 만든다. 상태 조회가 연결을 유발하지 않게 그대로 알린다.
        HikariPoolMXBean pool = ((HikariDataSource) dataSource).getHikariPoolMXBean();
        if (pool == null) {
            result.put("state", "NOT_STARTED");
            return result;
        }
        result.put("state", "RUNNING");
        result.put("active", pool.getActiveConnections());
        result.put("idle", pool.getIdleConnections());
        result.put("pending", pool.getThreadsAwaitingConnection());
        result.put("total", pool.getTotalConnections());
        return result;
    }
}
