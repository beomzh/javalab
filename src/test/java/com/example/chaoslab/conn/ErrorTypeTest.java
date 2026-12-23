package com.example.chaoslab.conn;

import org.junit.jupiter.api.Test;

import java.net.ConnectException;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorTypeTest {

    @Test
    void separatesWrongDatabaseFromWrongAccount() {
        assertThat(ErrorType.of(new SQLException("x", "3D000"))).isEqualTo(ErrorType.DB_NOT_FOUND);
        assertThat(ErrorType.of(new SQLException("x", "42000", 1049))).isEqualTo(ErrorType.DB_NOT_FOUND);
        assertThat(ErrorType.of(new SQLException("x", "42000", 1044))).isEqualTo(ErrorType.DB_NOT_FOUND);
        assertThat(ErrorType.of(new SQLException("x", "08006", 12514))).isEqualTo(ErrorType.DB_NOT_FOUND);
        assertThat(ErrorType.of(new SQLException("x", "28P01"))).isEqualTo(ErrorType.AUTH_FAILED);
        assertThat(ErrorType.of(new SQLException("x", "72000", 1017))).isEqualTo(ErrorType.AUTH_FAILED);
        assertThat(ErrorType.of(new SQLException("x", "42000", 1064))).isEqualTo(ErrorType.OTHER);
        assertThat(ErrorType.of(new SQLException("x", "08001", new ConnectException("Connection refused"))))
                .isEqualTo(ErrorType.CONNECT_REFUSED);
    }
}
