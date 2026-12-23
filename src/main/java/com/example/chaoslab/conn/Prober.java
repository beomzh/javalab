package com.example.chaoslab.conn;

import com.example.chaoslab.call.CallClient;
import com.example.chaoslab.call.CallRequest;
import com.example.chaoslab.call.CallResult;
import com.example.chaoslab.guard.OutboundGuard;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCredential;
import com.mongodb.ServerAddress;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import com.mongodb.connection.ClusterConnectionMode;
import org.bson.Document;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import javax.naming.InitialContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.sql.DataSource;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** 대상 하나를 단계별로 점검한다. DNS 해석 결과로 받은 IP로만 접속한다. */
@Component
class Prober {

    static final String PRIMARY = "primary";
    private static final int CONNECT_MILLIS = 3000;
    private static final int READ_MILLIS = 5000;

    private final OutboundGuard guard;
    private final CallClient calls;
    private final ObjectProvider<DataSource> primary;

    Prober(OutboundGuard guard, CallClient calls, ObjectProvider<DataSource> primary) {
        this.guard = guard;
        this.calls = calls;
        this.primary = primary;
    }

    ProbeResult probe(Target target) {
        ProbeResult result = new ProbeResult(target.getId());
        try {
            if (PRIMARY.equals(target.getId())) {
                dataSource(result, primary.getIfAvailable());
            } else if (target.getJndiName() != null) {
                DataSource[] found = new DataSource[1];
                result.stage("LOOKUP", () -> {
                    Object value = new InitialContext().lookup(target.getJndiName());
                    if (!(value instanceof DataSource)) {
                        throw new ProbeResult.Unexpected(ErrorType.NOT_FOUND, "DataSource가 아닙니다");
                    }
                    found[0] = (DataSource) value;
                    return null;
                });
                dataSource(result, found[0]);
            } else {
                network(result, target);
            }
        } catch (ProbeResult.StageFailed e) {
            // 어느 단계에서 왜 실패했는지는 result에 들어 있다
        }
        return result;
    }

    private void network(ProbeResult result, Target target) throws ProbeResult.StageFailed {
        InetAddress[] first = new InetAddress[1];
        int port = target.endpointPort();
        result.stage("DNS", () -> {
            InetAddress[] all = guard.resolve(target.endpointHost(), port);
            first[0] = all[0];
            List<String> names = new ArrayList<>();
            for (InetAddress address : all) {
                names.add(address.getHostAddress());
            }
            return String.join(", ", names);
        });
        if (target.getType() == Target.Type.DNS) {
            return;
        }
        InetAddress address = first[0];
        result.stage("TCP", () -> {
            connect(address, port).close();
            return address.getHostAddress() + ":" + port;
        });
        switch (target.getType()) {
            case TLS:
                tls(result, target.endpointHost(), address, port);
                break;
            case HTTP:
                if (target.getUrl().regionMatches(true, 0, "https:", 0, 6)) {
                    tls(result, target.endpointHost(), address, port);
                }
                http(result, target);
                break;
            case JDBC:
                jdbc(result, target, address);
                break;
            case MONGO:
                mongo(result, target, address);
                break;
            case REDIS:
                redis(result, target, address);
                break;
            default:
                break;
        }
    }

    private static Socket connect(InetAddress address, int port) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(address, port), CONNECT_MILLIS);
            socket.setSoTimeout(READ_MILLIS);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    private static void tls(ProbeResult result, String host, InetAddress address, int port)
            throws ProbeResult.StageFailed {
        result.stage("TLS", () -> {
            CertificateRecorder recorder = new CertificateRecorder();
            SSLSocketFactory factory = recorder.socketFactory();
            try (Socket plain = connect(address, port);
                 SSLSocket socket = (SSLSocket) factory.createSocket(plain, host, port, true)) {
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                socket.startHandshake();
                return socket.getSession().getProtocol() + ", " + recorder.describe();
            } catch (javax.net.ssl.SSLException e) {
                // 신뢰하지 않는 인증서라도 만료일과 이름은 원인을 찾는 데 필요하다
                String seen = recorder.describe();
                throw seen == null ? e : new ProbeResult.Unexpected(ErrorType.TLS_FAILED, e.getMessage() + " / " + seen);
            }
        });
    }

    private void http(ProbeResult result, Target target) throws ProbeResult.StageFailed {
        result.stage("HTTP", () -> {
            CallRequest request = new CallRequest();
            request.url = target.getUrl();
            request.connectTimeoutMs = CONNECT_MILLIS;
            request.readTimeoutMs = READ_MILLIS;
            request.keepAlive = false;
            CallResult response = calls.execute(request);
            if (response.error() != null) {
                throw response.error();
            }
            Integer expected = target.getExpectStatus();
            boolean ok = expected != null ? response.status() == expected
                    : response.status() >= 200 && response.status() < 400;
            if (!ok) {
                throw new ProbeResult.Unexpected(ErrorType.UNEXPECTED_STATUS, "상태 코드 " + response.status());
            }
            return "상태 코드 " + response.status();
        });
    }

    private static void jdbc(ProbeResult result, Target target, InetAddress address) throws ProbeResult.StageFailed {
        JdbcVendor vendor = JdbcVendor.of(target.getVendor());
        Connection[] opened = new Connection[1];
        try {
            result.stage("LOGIN", () -> {
                opened[0] = vendor.connect(address.getHostAddress(), target, CONNECT_MILLIS, READ_MILLIS);
                return target.getUsername();
            });
            query(result, opened[0], vendor.query());
        } finally {
            close(opened[0]);
        }
    }

    private static void dataSource(ProbeResult result, DataSource source) throws ProbeResult.StageFailed {
        Connection[] opened = new Connection[1];
        try {
            result.stage("BORROW", () -> {
                if (source == null) {
                    throw new ProbeResult.Unexpected(ErrorType.NOT_FOUND, "DataSource가 없습니다");
                }
                opened[0] = source.getConnection();
                return null;
            });
            query(result, opened[0], null);
        } finally {
            close(opened[0]);
        }
    }

    private static void query(ProbeResult result, Connection connection, String sql) throws ProbeResult.StageFailed {
        result.stage("QUERY", () -> {
            DatabaseMetaData meta = connection.getMetaData();
            String product = meta.getDatabaseProductName();
            String select = sql != null ? sql : product.startsWith("Oracle") ? "SELECT 1 FROM DUAL" : "SELECT 1";
            try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(select)) {
                rows.next();
            }
            String version = meta.getDatabaseProductVersion();
            return product + " " + (version == null ? "" : version.split("\\R")[0]);
        });
    }

    private static void close(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (java.sql.SQLException e) {
                // 점검은 이미 끝났고 닫다가 난 오류는 결과에 영향이 없다
            }
        }
    }

    private static void mongo(ProbeResult result, Target target, InetAddress address) throws ProbeResult.StageFailed {
        MongoClientSettings.Builder settings = MongoClientSettings.builder()
                // 레플리카셋이 알려주는 다른 주소로는 접속하지 않는다. 허용 목록 검사를 거치지 않은 주소이기 때문이다
                .applyToClusterSettings(cluster -> cluster
                        .hosts(Collections.singletonList(new ServerAddress(address, target.getPort())))
                        .mode(ClusterConnectionMode.SINGLE)
                        .serverSelectionTimeout(READ_MILLIS, TimeUnit.MILLISECONDS))
                .applyToSocketSettings(socket -> socket
                        .connectTimeout(CONNECT_MILLIS, TimeUnit.MILLISECONDS)
                        .readTimeout(READ_MILLIS, TimeUnit.MILLISECONDS));
        if (target.getUsername() != null && !target.getUsername().isEmpty()) {
            settings.credential(MongoCredential.createCredential(target.getUsername(), "admin",
                    String.valueOf(target.getPassword()).toCharArray()));
        }
        DriverCleanup.mongoUsed();
        try (MongoClient client = MongoClients.create(settings.build())) {
            result.stage("LOGIN", () -> {
                client.getDatabase("admin").runCommand(new Document("ping", 1));
                return target.getUsername();
            });
            result.stage("QUERY", () -> {
                MongoDatabase database = client.getDatabase(target.getDatabase());
                // ping은 인증 없이도 되므로 권한이 필요한 명령까지 실행해야 확인된다
                boolean empty = database.listCollectionNames().first() == null;
                MongoDatabase admin = client.getDatabase("admin");
                String version = admin.runCommand(new Document("buildInfo", 1)).getString("version");
                String replicaSet = admin.runCommand(new Document("isMaster", 1)).getString("setName");
                return "MongoDB " + version + ", " + (replicaSet == null ? "단독 서버" : "레플리카셋 " + replicaSet)
                        // 없는 DB 이름이어도 오류가 나지 않는다
                        + (empty ? ". 컬렉션이 없습니다. 비어 있거나 DB 이름이 틀렸을 수 있습니다" : "");
            });
        }
    }

    private static void redis(ProbeResult result, Target target, InetAddress address) throws ProbeResult.StageFailed {
        result.stage("PING", () -> {
            try (Socket socket = connect(address, target.getPort())) {
                OutputStream out = socket.getOutputStream();
                InputStream in = new BufferedInputStream(socket.getInputStream());
                if (target.getPassword() != null && !target.getPassword().isEmpty()) {
                    boolean user = target.getUsername() != null && !target.getUsername().isEmpty();
                    redisCommand(out, in, user ? new String[]{"AUTH", target.getUsername(), target.getPassword()}
                            : new String[]{"AUTH", target.getPassword()});
                }
                return redisCommand(out, in, "PING");
            }
        });
    }

    private static String redisCommand(OutputStream out, InputStream in, String... parts) throws Exception {
        ByteArrayOutputStream command = new ByteArrayOutputStream();
        command.write(("*" + parts.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
        for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            command.write(("$" + bytes.length + "\r\n").getBytes(StandardCharsets.US_ASCII));
            command.write(bytes);
            command.write('\r');
            command.write('\n');
        }
        out.write(command.toByteArray());
        out.flush();

        StringBuilder line = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) {
                throw new EOFException("응답 없이 연결이 끊겼습니다");
            }
            if (line.length() > 200) {
                break;
            }
            line.append((char) c);
        }
        String reply = line.toString().trim();
        if (reply.startsWith("+")) {
            return reply.substring(1);
        }
        boolean auth = reply.matches("-(NOAUTH|WRONGPASS|ERR invalid password|ERR AUTH|NOPERM).*");
        throw new ProbeResult.Unexpected(auth ? ErrorType.AUTH_FAILED
                : reply.startsWith("-") ? ErrorType.OTHER : ErrorType.PROTOCOL_ERROR, reply);
    }
}
