package com.example.javalab.guard;

import com.example.javalab.conn.Target;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 이 서버가 접속해도 되는 주소를 정한다. allowed-hosts를 비워 두면 클라우드 메타데이터 같은 특수 주소만 막는다. 연결 점검과 호출은 모두 여기서 받은 IP로 접속해야 한다.
 * 이름만 검사하면 검사 뒤에 DNS 응답이 바뀌어 다른 곳으로 접속할 수 있다.
 */
@Component
public class OutboundGuard {

    /** 링크 로컬 대역 밖에 있는 클라우드 메타데이터 주소. */
    private static final List<String> METADATA = java.util.Arrays.asList("100.100.100.200", "fd00:ec2:0:0:0:0:0:254");

    private final List<String> allowed = new ArrayList<>();
    private final Set<Integer> selfPorts = ConcurrentHashMap.newKeySet();
    private final boolean exposed;
    /** allowed-hosts를 적었는지. 적었으면 그 목록과 등록된 대상에만 접속한다. */
    private final boolean restricted;

    @Autowired
    public OutboundGuard(ChaosProperties properties, WebAccess access) {
        this(properties.getOutbound().getAllowedHosts(), properties.getTargets(), access.isExposed());
    }

    OutboundGuard(Collection<String> allowedHosts, Collection<Target> targets, boolean exposed) {
        for (String entry : allowedHosts) {
            if (!entry.trim().isEmpty()) {
                allowed.add(normalize(entry.trim()));
            }
        }
        this.restricted = !allowed.isEmpty();
        // 설정 파일은 서버 관리자가 쓰는 것이므로 거기 적힌 대상은 허용한다
        for (Target target : targets) {
            if (target.endpointHost() != null) {
                allowed.add(entry(normalize(target.endpointHost()), target.endpointPort()));
            }
        }
        this.exposed = exposed;
    }

    /** 이 앱이 받고 있는 포트. 자기 자신은 언제나 부를 수 있다. */
    public void registerSelf(int port) {
        selfPorts.add(port);
    }

    public void unregisterSelf(int port) {
        selfPorts.remove(port);
    }

    public boolean isSelf(String host, int port) {
        String name = normalize(host);
        try {
            return isLiteral(name) && InetAddress.getByName(name).isLoopbackAddress() && selfPorts.contains(port);
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /** 접속해도 되는 IP만 돌려준다. port가 0이면 포트는 따지지 않는다. */
    public InetAddress[] resolve(String host, int port) throws UnknownHostException {
        String name = normalize(host);
        boolean listed = !restricted || isListed(name, port);
        // 허용되지 않은 이름은 DNS 조회도 하지 않는다
        if (!listed && !isLiteral(name)) {
            throw denied(host, port);
        }
        List<InetAddress> usable = new ArrayList<>();
        boolean forbidden = false;
        for (InetAddress address : InetAddress.getAllByName(name)) {
            if (isForbidden(address)) {
                forbidden = true;
            } else if (listed || isOwnLoopback(address, port)) {
                usable.add(address);
            }
        }
        if (usable.isEmpty()) {
            if (forbidden) {
                throw new ChaosException(403, "TARGET_NOT_ALLOWED", "접속할 수 없는 특수 주소입니다: " + entry(host, port)
                        + ". 클라우드 메타데이터 등이 있는 주소라 설정과 관계없이 막습니다");
            }
            throw denied(host, port);
        }
        return usable.toArray(new InetAddress[0]);
    }

    /** 이 PC에서만 쓰는 환경이면 사용자가 직접 접속할 수 있는 곳이므로 localhost의 모든 포트를 허용한다. */
    private boolean isOwnLoopback(InetAddress address, int port) {
        return address.isLoopbackAddress() && (!exposed || selfPorts.contains(port));
    }

    private static boolean isForbidden(InetAddress address) {
        return address.isLinkLocalAddress() || address.isAnyLocalAddress() || address.isMulticastAddress()
                || METADATA.contains(address.getHostAddress());
    }

    private boolean isListed(String name, int port) {
        for (String entry : allowed) {
            if (entry.equals(name) || entry.equals(entry(name, port))
                    || port == 0 && entry.startsWith(name + ":") && entry.substring(name.length() + 1).matches("\\d+")
                    || entry.startsWith("*.") && name.endsWith(entry.substring(1))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLiteral(String name) {
        return "localhost".equals(name) || name.matches("\\d{1,3}(\\.\\d{1,3}){3}") || name.contains(":");
    }

    private static String entry(String name, int port) {
        return port > 0 ? name + ":" + port : name;
    }

    private static String normalize(String host) {
        if (host == null || host.trim().isEmpty()) {
            throw new ChaosException(400, "BAD_REQUEST", "주소가 비어 있습니다");
        }
        String name = host.toLowerCase(Locale.ROOT);
        if (name.startsWith("[") && name.contains("]")) {
            name = name.substring(1, name.indexOf(']')) + name.substring(name.indexOf(']') + 1);
        }
        return name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
    }

    private static ChaosException denied(String host, int port) {
        String shown = entry(host, port);
        return new ChaosException(403, "TARGET_NOT_ALLOWED", "허용되지 않은 주소입니다: " + shown
                + ". 필요하면 서버 설정의 chaos.outbound.allowed-hosts에 추가하세요");
    }
}
