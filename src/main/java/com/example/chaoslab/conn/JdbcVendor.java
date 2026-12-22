package com.example.chaoslab.conn;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Properties;

/** DB 종류별 접속 방법. 드라이버 옵션이 섞이지 않도록 URL은 여기서만 만든다. */
enum JdbcVendor {

    POSTGRES("org.postgresql.Driver", "jdbc:postgresql://%s:%d/%s", "SELECT 1") {
        @Override
        void timeouts(Properties p, int connectMillis, int readMillis) {
            p.setProperty("connectTimeout", seconds(connectMillis));
            p.setProperty("socketTimeout", seconds(readMillis));
        }
    },
    MYSQL("com.mysql.cj.jdbc.Driver", "jdbc:mysql://%s:%d/%s", "SELECT 1") {
        @Override
        void timeouts(Properties p, int connectMillis, int readMillis) {
            p.setProperty("connectTimeout", String.valueOf(connectMillis));
            p.setProperty("socketTimeout", String.valueOf(readMillis));
            p.setProperty("allowLoadLocalInfile", "false");
        }
    },
    MARIADB("org.mariadb.jdbc.Driver", "jdbc:mariadb://%s:%d/%s", "SELECT 1") {
        @Override
        void timeouts(Properties p, int connectMillis, int readMillis) {
            p.setProperty("connectTimeout", String.valueOf(connectMillis));
            p.setProperty("socketTimeout", String.valueOf(readMillis));
            p.setProperty("allowLocalInfile", "false");
        }
    },
    ORACLE("oracle.jdbc.OracleDriver", "jdbc:oracle:thin:@//%s:%d/%s", "SELECT 1 FROM DUAL") {
        @Override
        void timeouts(Properties p, int connectMillis, int readMillis) {
            p.setProperty("oracle.net.CONNECT_TIMEOUT", String.valueOf(connectMillis));
            p.setProperty("oracle.jdbc.ReadTimeout", String.valueOf(readMillis));
        }
    };

    private final String driver;
    private final String url;
    private final String query;

    JdbcVendor(String driver, String url, String query) {
        this.driver = driver;
        this.url = url;
        this.query = query;
    }

    abstract void timeouts(Properties properties, int connectMillis, int readMillis);

    static JdbcVendor of(String name) {
        try {
            return valueOf(String.valueOf(name).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("vendor는 postgres, mysql, mariadb, oracle 중 하나여야 합니다: " + name);
        }
    }

    String query() {
        return query;
    }

    Connection connect(String ip, Target target, int connectMillis, int readMillis) throws Exception {
        Properties properties = new Properties();
        if (target.getUsername() != null) {
            properties.setProperty("user", target.getUsername());
        }
        if (target.getPassword() != null) {
            properties.setProperty("password", target.getPassword());
        }
        timeouts(properties, connectMillis, readMillis);
        String host = ip.contains(":") ? "[" + ip + "]" : ip;
        // WAS에서는 DriverManager가 war 안의 드라이버를 찾지 못할 수 있어 직접 만든다
        Driver instance = (Driver) Class.forName(driver).getDeclaredConstructor().newInstance();
        Connection connection = instance.connect(
                String.format(Locale.ROOT, url, host, target.getPort(), target.getDatabase()), properties);
        if (connection == null) {
            throw new SQLException("드라이버가 주소를 받아들이지 않았습니다: " + driver);
        }
        return connection;
    }

    /** 0은 무제한을 뜻하므로 1초 아래로 내려가지 않게 한다. */
    private static String seconds(int millis) {
        return String.valueOf(Math.max(1, (millis + 999) / 1000));
    }
}
