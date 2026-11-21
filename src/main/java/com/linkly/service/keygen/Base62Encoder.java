package com.linkly.service.keygen;

public final class Base62Encoder {

    private static final String ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final int BASE = ALPHABET.length();
    private static final int TARGET_LENGTH = 7;
    private static final long MASK_21_BITS = (1L << 21) - 1;

    private Base62Encoder() {
    }

    /**
     * Reversibly permutes a 42-bit integer using a 3-round Feistel cipher to scatter sequential IDs.
     */
    public static long permute(long val) {
        long left = (val >> 21) & MASK_21_BITS;
        long right = val & MASK_21_BITS;
        for (int i = 0; i < 3; i++) {
            long roundKey = (i * 0x9E3779B9L) & MASK_21_BITS;
            long nextLeft = right;
            long nextRight = left ^ (((right * 1103515245L + roundKey) >> 5) & MASK_21_BITS);
            left = nextLeft;
            right = nextRight;
        }
        return (left << 21) | right;
    }

    /**
     * Encodes a 64-bit monotonic ID into a 7-character Base62 string with Feistel permutation.
     */
    public static String encode(long id) {
        if (id <= 0) {
            throw new IllegalArgumentException("ID must be positive: " + id);
        }
        long permuted = permute(id);
        StringBuilder sb = new StringBuilder();
        long temp = permuted;
        while (temp > 0) {
            sb.append(ALPHABET.charAt((int) (temp % BASE)));
            temp /= BASE;
        }
        while (sb.length() < TARGET_LENGTH) {
            sb.append('0');
        }
        return sb.reverse().toString();
    }
}
