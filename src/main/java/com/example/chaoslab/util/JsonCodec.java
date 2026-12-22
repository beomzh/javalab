package com.example.chaoslab.util;

/** Jackson 2와 3은 패키지가 달라 공통 코드에서는 이 인터페이스만 쓴다. */
public interface JsonCodec {

    String write(Object value);
}
