package com.example.chaoslab;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** 세 Spring Boot 세대에서 똑같이 쓸 수 있는 테스트용 요청. */
final class Http {

    final int status;
    final String body;
    private final HttpURLConnection connection;

    private Http(HttpURLConnection connection) throws IOException {
        this.connection = connection;
        this.status = connection.getResponseCode();
        InputStream stream = status < 400 ? connection.getInputStream() : connection.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (stream != null) {
            try (InputStream in = stream) {
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    out.write(buffer, 0, n);
                }
            }
        }
        this.body = out.toString("UTF-8");
    }

    static Http call(String method, int port, String path, String... headers) throws IOException {
        return send(method, port, path, null, headers);
    }

    static Http send(String method, int port, String path, String body, String... headers) throws IOException {
        HttpURLConnection connection =
                (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(20_000);
        for (int i = 0; i < headers.length; i += 2) {
            connection.setRequestProperty(headers[i], headers[i + 1]);
        }
        if (body != null) {
            connection.setDoOutput(true);
            connection.getOutputStream().write(body.getBytes("UTF-8"));
        }
        return new Http(connection);
    }

    String header(String name) {
        return connection.getHeaderField(name);
    }
}
