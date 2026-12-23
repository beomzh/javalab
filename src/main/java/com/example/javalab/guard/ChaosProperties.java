package com.example.javalab.guard;

import com.example.javalab.conn.Target;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** chaos.* 설정. 상한은 비워 두면 실행 형태에 맞는 기본값을 쓴다. */
@ConfigurationProperties("chaos")
public class ChaosProperties {

    private String instanceName;
    private String home;
    private String token;
    private int unlockMinutes = 30;
    private final Control control = new Control();
    private final Outbound outbound = new Outbound();
    private final FaultServer faultServer = new FaultServer();
    private Map<String, Integer> limits = new LinkedHashMap<>();
    private List<Target> targets = new ArrayList<>();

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

    public static class Outbound {
        private List<String> allowedHosts = new ArrayList<>();
        private int poolSize = 10;

        public List<String> getAllowedHosts() {
            return allowedHosts;
        }

        public void setAllowedHosts(List<String> allowedHosts) {
            this.allowedHosts = allowedHosts;
        }

        public int getPoolSize() {
            return poolSize;
        }

        public void setPoolSize(int poolSize) {
            this.poolSize = poolSize;
        }
    }

    public static class FaultServer {
        private String address = "127.0.0.1";

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }
    }

    public String getInstanceName() {
        return instanceName;
    }

    public void setInstanceName(String instanceName) {
        this.instanceName = instanceName;
    }

    /** 이 앱이 파일을 만드는 유일한 곳. */
    public Path homePath() {
        return (home == null || home.trim().isEmpty()
                ? Paths.get(System.getProperty("java.io.tmpdir"), "javalab") : Paths.get(home)).toAbsolutePath();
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

    public Outbound getOutbound() {
        return outbound;
    }

    public FaultServer getFaultServer() {
        return faultServer;
    }

    public Map<String, Integer> getLimits() {
        return limits;
    }

    public void setLimits(Map<String, Integer> limits) {
        this.limits = limits;
    }

    public List<Target> getTargets() {
        return targets;
    }

    public void setTargets(List<Target> targets) {
        this.targets = targets;
    }
}
