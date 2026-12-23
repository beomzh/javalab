package com.example.chaoslab.controller;

import com.example.chaoslab.guard.ChaosException;
import com.example.chaoslab.guard.DelayLimiter;
import com.example.chaoslab.guard.Limits;
import com.example.chaoslab.util.GeneratedResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 프록시, L4, 클라이언트의 타임아웃과 크기 제한을 확인하는 응답들. */
@RestController
@RequestMapping("/api/web")
public class WebController {

    private static final long MB = 1024 * 1024;

    private final Limits limits;
    private final DelayLimiter delays;

    public WebController(Limits limits, DelayLimiter delays) {
        this.limits = limits;
        this.delays = delays;
    }

    @GetMapping("/delay")
    public Map<String, Object> delay(@RequestParam("seconds") int seconds) throws InterruptedException {
        Limits.require("seconds", seconds, 0, limits.get(Limits.Key.DELAY_SECONDS));
        if (!delays.pause(seconds * 1000L)) {
            throw new ChaosException(503, "TOO_MANY_DELAYS", "지연 중인 응답이 너무 많습니다");
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("seconds", seconds);
        return ApiResponse.ok(data);
    }

    @GetMapping("/status/{code}")
    public ResponseEntity<Map<String, Object>> status(@PathVariable("code") int code,
                                                      @RequestParam(name = "message", defaultValue = "") String message) {
        Limits.require("code", code, 200, 599);
        if (code == 204 || code == 205 || code == 304) {
            return ResponseEntity.status(code).build();
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", code);
        data.put("message", message);
        return ResponseEntity.status(code).body(code < 400 ? ApiResponse.ok(data)
                : ApiResponse.error("REQUESTED_STATUS", message.isEmpty() ? "요청한 상태 코드입니다: " + code : message));
    }

    @GetMapping("/payload")
    public ResponseEntity<Resource> payload(@RequestParam("sizeMb") int sizeMb) {
        return ResponseEntity.ok().header("Content-Type", "application/json")
                .body(new GeneratedResource(size(sizeMb), "{\"data\":\"", "\"}"));
    }

    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam("sizeMb") int sizeMb) {
        return ResponseEntity.ok().header("Content-Type", "application/octet-stream")
                .header("Content-Disposition", "attachment; filename=\"chaos-" + sizeMb + "mb.bin\"")
                .body(new GeneratedResource(size(sizeMb), "", ""));
    }

    private long size(int sizeMb) {
        return Limits.require("sizeMb", sizeMb, limits.get(Limits.Key.PAYLOAD_MB)) * MB;
    }

    /** 본문을 저장하지 않고 크기와 체크섬만 계산한다. */
    @PostMapping("/upload")
    public Map<String, Object> upload(InputStream body) throws IOException, NoSuchAlgorithmException {
        long max = limits.get(Limits.Key.PAYLOAD_MB) * MB;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        long bytes = 0;
        long start = System.nanoTime();
        for (int n; (n = body.read(buffer)) > 0; ) {
            bytes += n;
            if (bytes > max) {
                throw new ChaosException(413, "LIMIT_EXCEEDED", "업로드는 " + max / MB + "MB까지입니다");
            }
            digest.update(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("bytes", bytes);
        data.put("sha256", hex.toString());
        data.put("ms", (System.nanoTime() - start) / 1_000_000);
        return ApiResponse.ok(data);
    }
}
