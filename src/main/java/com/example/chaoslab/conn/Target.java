package com.example.chaoslab.conn;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

/** 연결 점검 대상. 설정 파일과 JSON 요청이 함께 쓴다. */
public class Target {

    public enum Type { DNS, TCP, TLS, HTTP, JDBC, MONGO, REDIS }

    private String id;
    private Type type;
    private String host;
    private int port;
    private String url;
    private String vendor;
    private String database;
    private String username;
    private String password;
    private String jndiName;
    private Integer expectStatus;

    /** 접속할 주소. JNDI처럼 직접 접속하지 않으면 null. */
    public String endpointHost() {
        if (type == Type.HTTP) {
            return url == null ? null : URI.create(url).getHost();
        }
        return jndiName == null ? host : null;
    }

    public int endpointPort() {
        if (type != Type.HTTP) {
            return type == Type.DNS ? 0 : port;
        }
        URI uri = URI.create(url);
        return uri.getPort() > 0 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    /** 비밀번호는 설정 여부만 알린다. */
    Map<String, Object> snapshot() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("type", type);
        result.put("vendor", vendor);
        result.put("address", jndiName != null ? jndiName : type == Type.HTTP ? url
                : type == Type.DNS ? host : host + ":" + port);
        result.put("database", database);
        result.put("username", username);
        result.put("passwordSet", password != null && !password.isEmpty());
        return result;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        this.type = type;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getVendor() {
        return vendor;
    }

    public void setVendor(String vendor) {
        this.vendor = vendor;
    }

    public String getDatabase() {
        return database;
    }

    public void setDatabase(String database) {
        this.database = database;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getJndiName() {
        return jndiName;
    }

    public void setJndiName(String jndiName) {
        this.jndiName = jndiName;
    }

    public Integer getExpectStatus() {
        return expectStatus;
    }

    public void setExpectStatus(Integer expectStatus) {
        this.expectStatus = expectStatus;
    }
}
