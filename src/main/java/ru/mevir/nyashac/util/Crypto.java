package ru.mevir.nyashac.util;

public final class Crypto {

    private Crypto() {}

    public static String d(byte[] data, int key) {
        char[] out = new char[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (char) (data[i] ^ (key + (i % 7)));
        }
        return new String(out);
    }

    public static String s(int[] data, int seed) {
        char[] out = new char[data.length];
        for (int i = 0; i < data.length; i++) {
            int k = (seed ^ (i * 0x1F)) & 0xFFFF;
            out[i] = (char) ((data[i] ^ k) & 0xFFFF);
        }
        return new String(out);
    }
}
