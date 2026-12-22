package com.example.chaoslab.guard;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** chaos.* 설정. 상한은 비워 두면 실행 형태에 맞는 기본값을 쓴다. */
@ConfigurationProperties("chaos")
public class ChaosProperties {

    private String home;
    private String token;
    private int unlockMinutes = 30;
    private final Control control = new Control();
    private final Limits limits = new Limits();

    public static class Control {
        private String address = "127.0.0.1";
        private int port = 9090;

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }

    public static class Limits {
        private Integer cpuThreads;
        private Integer cpuSeconds;

        public Integer getCpuThreads() {
            return cpuThreads;
        }

        public void setCpuThreads(Integer cpuThreads) {
            this.cpuThreads = cpuThreads;
        }

        public Integer getCpuSeconds() {
            return cpuSeconds;
        }

        public void setCpuSeconds(Integer cpuSeconds) {
            this.cpuSeconds = cpuSeconds;
        }
    }

    public String getHome() {
        return home;
    }

    public void setHome(String home) {
        this.home = home;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public int getUnlockMinutes() {
        return unlockMinutes;
    }

    public void setUnlockMinutes(int unlockMinutes) {
        this.unlockMinutes = unlockMinutes;
    }

    public Control getControl() {
        return control;
    }

    public Limits getLimits() {
        return limits;
    }
}
