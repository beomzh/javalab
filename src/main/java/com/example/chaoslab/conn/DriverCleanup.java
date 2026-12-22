package com.example.chaoslab.conn;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Collections;

/** war를 내린 뒤에도 드라이버가 WAS에 남아 메모리가 새지 않게 한다. */
@Component
class DriverCleanup implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(DriverCleanup.class);
    private static final String MYSQL_CLEANER = "com.mysql.cj.jdbc.AbandonedConnectionCleanupThread";
    private static final String MONGO_POOL = "com.mongodb.internal.connection.PowerOfTwoBufferPool";

    private static volatile boolean mongoUsed;

    /** MongoDB 드라이버를 쓰기 전에 부른다. 쓰지 않았으면 내릴 때 드라이버를 새로 읽지 않는다. */
    static void mongoUsed() {
        mongoUsed = true;
    }

    @Override
    public void destroy() {
        if (mongoUsed) {
            stopMongoPruner();
        }
        deregisterJdbcDrivers();
    }

    /** 드라이버가 전역으로 띄우는 버퍼 정리 스레드는 클라이언트를 닫아도 남고, 멈추는 공개 API가 없다. */
    private static void stopMongoPruner() {
        try {
            Class<?> type = Class.forName(MONGO_POOL);
            if (type.getClassLoader() != DriverCleanup.class.getClassLoader()) {
                return;
            }
            Method stop = type.getDeclaredMethod("disablePruning");
            stop.setAccessible(true);
            stop.invoke(type.getField("DEFAULT").get(null));
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warn("MongoDB 정리 스레드를 멈추지 못했습니다", e);
        }
    }

    private static void deregisterJdbcDrivers() {
        ClassLoader own = DriverCleanup.class.getClassLoader();
        boolean mysql = false;
        for (Driver driver : Collections.list(DriverManager.getDrivers())) {
            // WAS가 공용으로 올려 둔 드라이버는 다른 앱도 쓰므로 건드리지 않는다
            if (driver.getClass().getClassLoader() != own) {
                continue;
            }
            mysql |= driver.getClass().getName().startsWith("com.mysql.");
            try {
                DriverManager.deregisterDriver(driver);
            } catch (SQLException | SecurityException e) {
                log.warn("JDBC 드라이버를 정리하지 못했습니다: {}", driver.getClass().getName(), e);
            }
        }
        if (mysql) {
            try {
                Class.forName(MYSQL_CLEANER).getMethod("checkedShutdown").invoke(null);
            } catch (ReflectiveOperationException e) {
                log.warn("MySQL 정리 스레드를 멈추지 못했습니다", e);
            }
        }
    }
}
