package com.example.chaoslab.call;

import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.ChaosProperties;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.guard.OutboundGuard;
import com.example.chaoslab.guard.Scenario;
import com.example.chaoslab.job.Job;
import com.example.chaoslab.job.ScenarioRunner;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** HTTP로는 흉내 낼 수 없는 고장을 소켓으로 재현한다. */
@Service
public class FaultServer {

    public enum Mode { HANG, RESET, DRIP, TRUNCATE, GARBAGE }

    private static final int MAX_CONNECTIONS = 50;
    private static final int DRIP_BYTES = 1000;

    private final ChaosProperties properties;
    private final ScenarioRunner runner;
    private final OutboundGuard guard;
    private final Limits limits;

    public FaultServer(ChaosProperties properties, ScenarioRunner runner, OutboundGuard guard, Limits limits) {
        this.properties = properties;
        this.runner = runner;
        this.guard = guard;
        this.limits = limits;
    }

    public Job start(Mode mode, int port, int minutes) {
        if (port != 0) {
            Limits.require("port", port, 1024, 65535);
        }
        Limits.require("minutes", minutes, limits.get(Limits.Key.JOB_MINUTES));
        ServerSocket server;
        try {
            server = new ServerSocket(port, 50, InetAddress.getByName(properties.getFaultServer().getAddress()));
        } catch (IOException e) {
            throw new ChaosException(409, "PORT_UNAVAILABLE", "포트를 열지 못했습니다: " + e.getMessage());
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("mode", mode);
        params.put("port", server.getLocalPort());
        try {
            Job job = runner.start(Scenario.FAULT_SERVER, params, minutes * 60L, running -> serve(running, server, mode));
            guard.registerSelf(server.getLocalPort());
            return job;
        } catch (RuntimeException | Error e) {
            closeQuietly(server);
            throw e;
        }
    }

    private void serve(Job job, ServerSocket server, Mode mode) throws IOException {
        Set<Socket> open = ConcurrentHashMap.newKeySet();
        int accepted = 0;
        try {
            // accept는 인터럽트로 깨지지 않으므로 주기적으로 중지 요청을 확인한다
            server.setSoTimeout(200);
            while (!job.isStopRequested()) {
                Socket socket;
                try {
                    socket = server.accept();
                } catch (SocketTimeoutException e) {
                    continue;
                }
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("accepted", ++accepted);
                job.setResult(result);
                if (open.size() >= MAX_CONNECTIONS) {
                    socket.close();
                    continue;
                }
                open.add(socket);
                Thread thread = new Thread(() -> {
                    try {
                        misbehave(socket, mode);
                    } catch (IOException | InterruptedException e) {
                        // 상대가 먼저 끊었거나 중지됐다. 고장 난 서버라 할 일이 없다
                    } finally {
                        closeQuietly(socket);
                        open.remove(socket);
                    }
                }, "chaos-" + job.getId() + "-" + accepted);
                thread.setDaemon(true);
                thread.start();
            }
        } finally {
            guard.unregisterSelf(server.getLocalPort());
            server.close();
            open.forEach(FaultServer::closeQuietly);
        }
    }

    private static void misbehave(Socket socket, Mode mode) throws IOException, InterruptedException {
        readRequest(socket);
        OutputStream out = socket.getOutputStream();
        switch (mode) {
            case HANG:
                // 상대가 끊거나 중지될 때까지 아무것도 보내지 않는다
                socket.setSoTimeout(0);
                while (socket.getInputStream().read() >= 0) {
                    continue;
                }
                break;
            case RESET:
                // 남은 데이터를 버리고 FIN 대신 RST를 보낸다
                socket.setSoLinger(true, 0);
                break;
            case DRIP:
                header(out, DRIP_BYTES);
                for (int i = 0; i < DRIP_BYTES; i++) {
                    out.write('.');
                    out.flush();
                    Thread.sleep(500);
                }
                break;
            case TRUNCATE:
                header(out, DRIP_BYTES);
                out.write("cut".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                break;
            case GARBAGE:
                out.write("\u0001\u0002 this is not http\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                break;
            default:
                throw new IllegalStateException(mode.name());
        }
    }

    private static void header(OutputStream out, int length) throws IOException {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: " + length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    /** 요청을 읽지 않고 닫으면 모드와 상관없이 RST가 나가므로 헤더 끝까지 읽는다. */
    private static void readRequest(Socket socket) throws IOException {
        socket.setSoTimeout(2000);
        InputStream in = socket.getInputStream();
        try {
            int matched = 0;
            for (int read = 0, c; read < 16_384 && matched < 4 && (c = in.read()) >= 0; read++) {
                matched = c == "\r\n\r\n".charAt(matched) ? matched + 1 : c == '\r' ? 1 : 0;
            }
        } catch (SocketTimeoutException e) {
            // HTTP가 아닌 클라이언트일 수 있다
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException e) {
            // 이미 닫혔다
        }
    }
}
