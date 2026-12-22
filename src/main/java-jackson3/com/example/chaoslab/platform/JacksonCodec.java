package com.example.chaoslab.platform;

import com.example.chaoslab.util.JsonCodec;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Component
class JacksonCodec implements JsonCodec {

    private final JsonMapper mapper;

    JacksonCodec(JsonMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String write(Object value) {
        return mapper.writeValueAsString(value);
    }

    @Override
    public Object read(String json) {
        try {
            return mapper.readValue(json, Object.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("JSON이 아닙니다", e);
        }
    }
}
