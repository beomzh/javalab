package com.example.chaoslab.env;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentDetectionTest {

    @Test
    void masksValuesThatMayHoldSecrets() {
        assertThat(JvmArguments.mask(Arrays.asList(
                "-Xmx512m", "-XX:+UseG1GC", "-Ddb.password=secret", "-javaagent:/apm.jar=key", "-Dflag")))
                .containsExactly("-Xmx512m", "-XX:+UseG1GC", "-Ddb.password=***", "-javaagent:/apm.jar=***", "-Dflag");
    }

    @Test
    void detectsDeployment() {
        assertThat(Deployment.detect("EXTERNAL_WAS", "/opt/tomcat/bin/bootstrap.jar")).isEqualTo(Deployment.EXTERNAL_WAS);
        assertThat(Deployment.detect(null, "app.jar")).isEqualTo(Deployment.JAR);
        assertThat(Deployment.detect(null, "app.war")).isEqualTo(Deployment.EXECUTABLE_WAR);
        assertThat(Deployment.detect(null, "classes" + File.pathSeparator + "lib.jar")).isEqualTo(Deployment.IDE);
    }

    @Test
    void readsCgroupV2(@TempDir Path root) throws IOException {
        write(root, ".dockerenv", "");
        write(root, "sys/fs/cgroup/cgroup.controllers", "cpu memory pids");
        write(root, "sys/fs/cgroup/memory.max", "536870912\n");
        write(root, "sys/fs/cgroup/cpu.max", "150000 100000\n");
        write(root, "sys/fs/cgroup/pids.max", "max\n");

        Map<String, Object> limits = new ContainerLimits(root).read(false);

        assertThat(limits).containsEntry("container", true).containsEntry("cgroupVersion", 2)
                .containsEntry("memoryLimitBytes", 536870912L).containsEntry("cpuLimit", 1.5)
                .containsEntry("pidsLimit", null);
    }

    @Test
    void readsCgroupV1Unlimited(@TempDir Path root) throws IOException {
        write(root, "sys/fs/cgroup/memory/memory.limit_in_bytes", "9223372036854771712\n");
        write(root, "sys/fs/cgroup/cpu/cpu.cfs_quota_us", "-1\n");
        write(root, "sys/fs/cgroup/cpu/cpu.cfs_period_us", "100000\n");

        assertThat(new ContainerLimits(root).read(false)).containsEntry("cgroupVersion", 1)
                .containsEntry("memoryLimitBytes", null).containsEntry("cpuLimit", null);
    }

    private static void write(Path root, String name, String content) throws IOException {
        Path path = root.resolve(name);
        Files.createDirectories(path.getParent());
        Files.write(path, content.getBytes("UTF-8"));
    }
}
