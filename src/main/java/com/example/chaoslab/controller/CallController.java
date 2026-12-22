package com.example.chaoslab.controller;

import com.example.chaoslab.call.CallRequest;
import com.example.chaoslab.call.CallService;
import com.example.chaoslab.call.FaultServer;
import com.example.chaoslab.guard.AccessPolicy;
import com.example.chaoslab.guard.ChaosException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/call")
public class CallController {

    public static class BurstRequest {
        public CallRequest request;
        public int count = 100;
        public int concurrency = 5;
    }

    public static class RelayRequest {
        public List<String> hops = new ArrayList<>();
        public boolean forwardToken;
    }

    private final CallService calls;
    private final FaultServer faults;

    public CallController(CallService calls, FaultServer faults) {
        this.calls = calls;
        this.faults = faults;
    }

    @PostMapping("/send")
    public Map<String, Object> send(@RequestBody CallRequest request) {
        return ApiResponse.ok(calls.send(request).snapshot());
    }

    @PostMapping("/burst")
    public Map<String, Object> burst(@RequestBody BurstRequest burst) {
        if (burst.request == null) {
            throw new ChaosException(400, "BAD_REQUEST", "request가 필요합니다");
        }
        return ApiResponse.ok(calls.burst(burst.request, burst.count, burst.concurrency).snapshot());
    }

    @PostMapping("/relay")
    public Map<String, Object> relay(@RequestBody RelayRequest relay,
                                     @RequestHeader(name = "X-Chaos-Hop", required = false) String hop,
                                     @RequestHeader(name = AccessPolicy.TOKEN_HEADER, required = false) String token) {
        return ApiResponse.ok(calls.relay(relay.hops, hop, token, relay.forwardToken));
    }

    @GetMapping("/history")
    public Map<String, Object> history() {
        return ApiResponse.ok(calls.history());
    }

    @PostMapping("/fault-server")
    public Map<String, Object> faultServer(@RequestParam("mode") FaultServer.Mode mode,
                                           @RequestParam(name = "port", defaultValue = "0") int port,
                                           @RequestParam(name = "minutes", defaultValue = "10") int minutes) {
        return ApiResponse.ok(faults.start(mode, port, minutes).snapshot());
    }
}
