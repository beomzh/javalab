package com.example.chaoslab.controller;

import com.example.chaoslab.guard.ChaosException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

@RestControllerAdvice
public class ApiErrors {

    @ExceptionHandler(ChaosException.class)
    public ResponseEntity<Map<String, Object>> rejected(ChaosException e) {
        return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> missing(MissingServletRequestParameterException e) {
        return ResponseEntity.status(400).body(
                ApiResponse.error("BAD_REQUEST", e.getParameterName() + " 값이 필요합니다"));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(400).body(
                ApiResponse.error("BAD_REQUEST", "본문을 읽을 수 없습니다. JSON 형식과 값의 종류를 확인하세요"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> mismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.status(400).body(
                ApiResponse.error("BAD_REQUEST", e.getName() + " 값의 형식이 맞지 않습니다"));
    }
}
