package com.example.chaoslab.conn;

import com.example.chaoslab.guard.ChaosException;

import javax.naming.NamingException;
import javax.net.ssl.SSLException;
import java.io.EOFException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.sql.SQLException;
import java.util.Locale;

/** 연결 점검과 호출이 함께 쓰는 오류 분류. */
public enum ErrorType {

    NOT_ALLOWED("서버 설정의 허용 목록에 없는 주소입니다."),
    DNS_FAILED("이름을 찾지 못했습니다. 오타와 DNS 설정을 확인하세요."),
    CONNECT_REFUSED("상대 서버가 바로 거절했습니다. 프로세스가 떠 있는지, 포트가 맞는지 확인하세요."),
    CONNECT_TIMEOUT("접속 요청에 응답이 없습니다. 방화벽과 라우팅을 확인하세요."),
    UNREACHABLE("상대까지 가는 경로가 없습니다. 네트워크 설정을 확인하세요."),
    READ_TIMEOUT("연결은 됐지만 제한 시간 안에 응답이 없습니다. 상대의 처리 지연을 확인하세요."),
    TOTAL_TIMEOUT("응답이 조금씩 오지만 전체 제한 시간을 넘겼습니다."),
    RESET("상대가 연결을 끊었습니다. 유휴 타임아웃, L4, 프로세스 종료를 확인하세요."),
    INCOMPLETE_RESPONSE("응답을 받는 도중에 연결이 끊겼습니다."),
    PROTOCOL_ERROR("상대의 응답이 예상한 프로토콜이 아닙니다. 포트가 맞는지 확인하세요."),
    TLS_FAILED("TLS 연결에 실패했습니다. 인증서 만료일, 이름, 신뢰 여부를 확인하세요."),
    AUTH_FAILED("네트워크는 정상입니다. 계정과 비밀번호를 확인하세요."),
    DB_NOT_FOUND("서버에는 접속됐습니다. DB 이름(Oracle은 서비스 이름)이 맞는지, 이 계정에 그 DB 권한이 있는지 확인하세요."),
    POOL_TIMEOUT("커넥션 풀에서 빌리지 못했습니다. 누수나 풀 크기를 확인하세요."),
    UNEXPECTED_STATUS("응답은 왔지만 기대한 상태 코드가 아닙니다."),
    NOT_FOUND("등록된 이름을 찾지 못했습니다. WAS의 리소스 설정을 확인하세요."),
    OTHER("오류 메시지를 확인하세요.");

    private final String hint;

    ErrorType(String hint) {
        this.hint = hint;
    }

    public String hint() {
        return hint;
    }

    /** 바깥 예외부터 원인까지 내려가며 처음 알아본 것으로 정한다. */
    public static ErrorType of(Throwable error) {
        Throwable cause = error;
        for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
            ErrorType type = single(cause);
            if (type != null) {
                return type;
            }
        }
        return OTHER;
    }

    private static ErrorType single(Throwable e) {
        String name = e.getClass().getSimpleName();
        String message = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        if (e instanceof ChaosException) {
            return NOT_ALLOWED;
        }
        // 드라이버와 HTTP 클라이언트의 예외는 이름으로 구분한다
        switch (name) {
            case "ConnectionRequestTimeoutException":
                return POOL_TIMEOUT;
            case "SQLTransientConnectionException":
                // Hikari는 DB가 꺼져 있을 때도 이 예외를 던지고, 그때는 원인이 따로 있다
                return e.getCause() == null ? POOL_TIMEOUT : null;
            case "ConnectTimeoutException":
                return CONNECT_TIMEOUT;
            case "NoHttpResponseException":
                return RESET;
            case "ConnectionClosedException":
            case "TruncatedChunkException":
                return INCOMPLETE_RESPONSE;
            case "ProtocolException":
            case "UnsupportedHttpVersionException":
            case "ParseException":
            case "MessageConstraintException":
                return PROTOCOL_ERROR;
            case "MongoSecurityException":
                return AUTH_FAILED;
            case "MongoSocketReadTimeoutException":
                return READ_TIMEOUT;
            case "MongoCommandException":
                return message.contains("unauthorized") || message.contains("requires authentication")
                        ? AUTH_FAILED : null;
            default:
                break;
        }
        if (e instanceof UnknownHostException) {
            return DNS_FAILED;
        }
        if (e instanceof SocketTimeoutException) {
            return message.contains("connect") ? CONNECT_TIMEOUT : READ_TIMEOUT;
        }
        if (e instanceof NoRouteToHostException) {
            return UNREACHABLE;
        }
        if (e instanceof ConnectException) {
            return message.contains("timed out") ? CONNECT_TIMEOUT
                    : message.contains("unreachable") ? UNREACHABLE : CONNECT_REFUSED;
        }
        if (e instanceof SSLException) {
            return TLS_FAILED;
        }
        if (e instanceof SocketException) {
            return message.contains("unreachable") ? UNREACHABLE : RESET;
        }
        if (e instanceof EOFException) {
            return RESET;
        }
        if (e instanceof NamingException) {
            return NOT_FOUND;
        }
        if (e instanceof SQLException) {
            SQLException sql = (SQLException) e;
            String state = String.valueOf(sql.getSQLState());
            // ORA-01005, ORA-01017은 SQLState로 구분되지 않는다
            if (state.startsWith("28") || sql.getErrorCode() == 1017 || sql.getErrorCode() == 1005) {
                return AUTH_FAILED;
            }
            if (isDatabaseMissing(state, sql.getErrorCode())) {
                return DB_NOT_FOUND;
            }
        }
        return null;
    }

    private static boolean isDatabaseMissing(String state, int code) {
        // PostgreSQL 3D000. MySQL은 없으면 1049, 권한이 없는 계정에는 있는지 알려주지 않고 1044로 답한다
        return "3D000".equals(state) || "42000".equals(state) && (code == 1049 || code == 1044)
                // Oracle 리스너가 서비스 이름(12514)이나 SID(12505)를 모른다
                || code == 12514 || code == 12505;
    }
}
