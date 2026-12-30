package com.nexus.testsupport;

import java.io.InputStream;
import java.util.Arrays;
import java.util.Objects;

/** Flux de {@code size} octets {@code x} produits à la lecture, pour tester une borne sans en allouer la taille. */
public final class GeneratedInputStream extends InputStream {

    private long remaining;

    public GeneratedInputStream(long size) {
        remaining = size;
    }

    @Override
    public int read() {
        if (remaining == 0L) {
            return -1;
        }
        remaining--;
        return 'x';
    }

    @Override
    public int read(byte[] buffer, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        if (length == 0) {
            return 0;
        }
        if (remaining == 0L) {
            return -1;
        }
        int read = (int) Math.min(length, remaining);
        Arrays.fill(buffer, offset, offset + read, (byte) 'x');
        remaining -= read;
        return read;
    }
}
