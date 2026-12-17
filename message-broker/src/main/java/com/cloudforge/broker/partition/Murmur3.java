package com.cloudforge.broker.partition;

import java.util.Objects;

/**
 * MurmurHash3, x86 32-bit variant, over raw bytes.
 *
 * <p>The broker hashes the key bytes exactly as the producer sent
 * them, with seed 0, so the partition of a key never depends on a
 * character encoding, the JVM or the broker version. Blocks are read
 * as little-endian integers, as in the reference implementation.
 */
public final class Murmur3 {

    private static final int C1 = 0xcc9e2d51;
    private static final int C2 = 0x1b873593;

    private Murmur3() {
    }

    /** The 32-bit hash of the bytes with the seed. */
    public static int hash32(byte[] data, int seed) {

        Objects.requireNonNull(data, "Data is required");

        int length = data.length;
        int blocks = length / 4;
        int h1 = seed;

        for (int i = 0; i < blocks; i++) {
            int offset = i * 4;
            int k1 = (data[offset] & 0xff)
                    | (data[offset + 1] & 0xff) << 8
                    | (data[offset + 2] & 0xff) << 16
                    | (data[offset + 3] & 0xff) << 24;

            h1 ^= mixK1(k1);
            h1 = Integer.rotateLeft(h1, 13);
            h1 = h1 * 5 + 0xe6546b64;
        }

        int tail = blocks * 4;
        int k1 = 0;

        switch (length & 3) {
            case 3:
                k1 ^= (data[tail + 2] & 0xff) << 16;
                // fall through
            case 2:
                k1 ^= (data[tail + 1] & 0xff) << 8;
                // fall through
            case 1:
                k1 ^= data[tail] & 0xff;
                h1 ^= mixK1(k1);
                break;
            default:
                break;
        }

        h1 ^= length;

        return fmix32(h1);
    }

    private static int mixK1(int k1) {
        k1 *= C1;
        k1 = Integer.rotateLeft(k1, 15);
        k1 *= C2;
        return k1;
    }

    private static int fmix32(int h) {
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }
}
