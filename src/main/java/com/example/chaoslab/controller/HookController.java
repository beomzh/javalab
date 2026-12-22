package com.example.chaoslab.controller;

import com.example.chaoslab.call.HookRule;
import com.example.chaoslab.call.HookService;
import com.example.chaoslab.guard.Caller;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.WebRequest;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class HookController {

    private final HookService hooks;

    public HookController(HookService hooks) {
        this.hooks = hooks;
    }

    @RequestMapping({"/hook/{channel}", "/hook/{channel}/**"})
    public ResponseEntity<byte[]> receive(@PathVariable("channel") String channel, HttpMethod method,
                                          @RequestHeader MultiValueMap<String, String> headers,
                                          InputStream body, WebRequest request)
            throws IOException, InterruptedException {
        HookService.Reply reply = hooks.receive(channel, method.name(), attribute(request, Caller.PATH_ATTRIBUTE),
                attribute(request, Caller.QUERY_ATTRIBUTE), flatten(headers), Caller.current().getIp(), body);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(reply.status)
                // 응답 내용은 자유롭게 정할 수 있으므로 브라우저가 이 앱의 화면처럼 실행하지 못하게 한다
                .header("Content-Security-Policy", "sandbox")
                .header("X-Content-Type-Options", "nosniff");
        if (reply.body.length == 0 || reply.status == 204 || reply.status == 304) {
            return response.build();
        }
        return response.header("Content-Type", reply.contentType).body(reply.body);
    }

    /** 프록시가 무엇을 바꿨는지 볼 수 있게 받은 내용을 그대로 돌려준다. */
    @RequestMapping("/api/web/echo")
    public Map<String, Object> echo(HttpMethod method, @RequestHeader MultiValueMap<String, String> headers,
                                    InputStream body, WebRequest request) throws IOException {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("method", method.name());
        data.put("path", attribute(request, Caller.PATH_ATTRIBUTE));
        data.put("query", attribute(request, Caller.QUERY_ATTRIBUTE));
        data.put("ip", Caller.current().getIp());
        data.putAll(hooks.describe(flatten(headers), body));
        return ApiResponse.ok(data);
    }

    @GetMapping("/api/hook")
    public Map<String, Object> list() {
        return ApiResponse.ok(hooks.list());
    }

    @GetMapping("/api/hook/{channel}/requests")
    public Map<String, Object> requests(@PathVariable("channel") String channel) {
        return ApiResponse.ok(hooks.requests(channel));
    }

    @PutMapping("/api/hook/{channel}/rule")
    public Map<String, Object> rule(@PathVariable("channel") String channel, @RequestBody HookRule rule) {
        hooks.setRule(channel, rule);
        return ApiResponse.ok(rule);
    }

    @PostMapping("/api/hook/{channel}/replay/{id}")
    public Map<String, Object> replay(@PathVariable("channel") String channel, @PathVariable("id") String id,
                                      @RequestParam("targetId") String targetId) {
        return ApiResponse.ok(hooks.replay(channel, id, targetId).snapshot());
    }

    @DeleteMapping("/api/hook/{channel}")
    public Map<String, Object> remove(@PathVariable("channel") String channel) {
        hooks.remove(channel);
        return ApiResponse.ok(null);
    }

    private static String attribute(WebRequest request, String name) {
        return (String) request.getAttribute(name, RequestAttributes.SCOPE_REQUEST);
    }

    private static Map<String, String> flatten(MultiValueMap<String, String> headers) {
        Map<String, String> result = new LinkedHashMap<>();
        headers.forEach((name, values) -> result.put(name, String.join(", ", values)));
        return result;
    }
}
