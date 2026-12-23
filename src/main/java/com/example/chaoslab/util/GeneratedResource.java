package com.example.chaoslab.util;

import org.springframework.core.io.AbstractResource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** 정해진 크기의 내용을 읽을 때마다 만들어 낸다. 크기와 상관없이 힙을 쓰지 않는다. */
public final class GeneratedResource extends AbstractResource {

    private static final byte[] FILL = "0123456789abcdefghijklmnopqrstuvwxyz".getBytes(StandardCharsets.US_ASCII);

    private final long size;
    private final byte[] prefix;
    private final byte[] suffix;

    public GeneratedResource(long size, String prefix, String suffix) {
        this.size = size;
        this.prefix = prefix.getBytes(StandardCharsets.US_ASCII);
        this.suffix = suffix.getBytes(StandardCharsets.US_ASCII);
    }

    @Override
    public String getDescription() {
        return "generated " + size + " bytes";
    }

    @Override
    public boolean exists() {
        return true;
    }

    @Override
    public long contentLength() {
        return size;
    }

    @Override
    public InputStream getInputStream() {
        return new InputStream() {
            private long position;

            @Override
            public int read() {
                return position < size ? at(position++) : -1;
            }

            @Override
            public int read(byte[] target, int offset, int length) {
                if (position >= size) {
                    return -1;
                }
                int count = (int) Math.min(length, size - position);
                for (int i = 0; i < count; i++) {
                    target[offset + i] = at(position++);
                }
                return count;
            }
        };
    }

    private byte at(long position) {
        if (position < prefix.length) {
            return prefix[(int) position];
        }
        long fromEnd = size - position;
        return fromEnd <= suffix.length ? suffix[(int) (suffix.length - fromEnd)] : FILL[(int) (position % FILL.length)];
    }

    /** 같은 크기라도 서로 다른 응답이다. */
    @Override
    public boolean equals(Object other) {
        return this == other;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(this);
    }
}
