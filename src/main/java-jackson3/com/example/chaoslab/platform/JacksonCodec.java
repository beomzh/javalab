package com.example.chaoslab.platform;

import com.example.chaoslab.util.JsonCodec;
import org.springframework.stereotype.Component;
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
}
