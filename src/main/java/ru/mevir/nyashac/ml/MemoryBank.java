package ru.mevir.nyashac.ml;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class MemoryBank {

    static final int FEATURES = HybridNeuralModel.FEATURE_COUNT;

    static final int GEO = 4;

    static final class Proto {
        final int[] tokens;
        final short[] u2;
        final float[] geo;
        final double[] features;
        final int label;

        Proto(int[] tokens, short[] u2, float[] geo, double[] features, int label) {
            this.tokens = tokens;
            this.u2 = u2;
            this.geo = geo;
            this.features = features;
            this.label = label;
        }
    }

    private int capacity;
    private final List<Proto> items;
    private long seen = 0;

    MemoryBank(int capacity) {
        this(capacity, new ArrayList<>());
    }

    static MemoryBank copyOf(MemoryBank other, int capacity) {
        MemoryBank copy = new MemoryBank(capacity);
        if (other != null) {
            copy.items.addAll(other.items);
            copy.seen = other.seen;
            copy.capacity = other.capacity;
        }
        return copy;
    }

    private MemoryBank(int capacity, List<Proto> items) {
        this.capacity = Math.max(1, capacity);
        this.items = items;
    }

    int size() {
        return items.size();
    }

    void clear() {
        items.clear();
        seen = 0;
    }

    void add(byte[] tokens, short[] u2, float[] geo, double[] features, int label, Random rng) {
        seen++;
        int n = Math.min(HybridNeuralModel.SEQ_LEN, tokens.length);
        int[] t = new int[n];
        for (int i = 0; i < n; i++) t[i] = tokens[i] & 0xFF;
        short[] u = new short[Math.min(u2.length, n * 2)];
        System.arraycopy(u2, 0, u, 0, u.length);
        Proto p = new Proto(t, u, geo == null ? new float[GEO] : geo.clone(),
                features == null ? new double[FEATURES] : features.clone(), label);
        if (items.size() < capacity) {
            items.add(p);
        } else {
            int at = rng.nextInt((int) Math.min(Integer.MAX_VALUE, seen));
            if (at < items.size()) items.set(at, p);
        }
    }

    void addAll(MemoryBank other) {
        if (other == null) return;
        for (Proto p : other.items) {
            if (items.size() >= capacity) break;
            items.add(new Proto(p.tokens.clone(), p.u2.clone(), p.geo.clone(), p.features.clone(), p.label));
        }
    }

    Proto sample(Random rng) {
        return items.get(rng.nextInt(items.size()));
    }

    void save(DataOutputStream out) throws IOException {
        out.writeInt(items.size());
        for (Proto p : items) {
            out.writeInt(p.label);
            out.writeInt(p.tokens.length);
            for (int t : p.tokens) out.writeByte(t & 0xFF);
            for (short v : p.u2) out.writeShort(v);
            for (float g : p.geo) out.writeByte(quantGeo(g));
            for (int j = 0; j < FEATURES; j++) {
                out.writeFloat((float) (j < p.features.length ? p.features[j] : 0.0));
            }
        }
    }

    static MemoryBank load(DataInputStream in, int capacity) throws IOException {
        int count = in.readInt();
        if (count < 0 || count > 100_000) throw new IOException("Corrupt memory bank");
        List<Proto> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int label = in.readInt();
            int len = in.readInt();
            if (len < 0 || len > HybridNeuralModel.SEQ_LEN) throw new IOException("Corrupt memory bank");
            int[] tokens = new int[len];
            for (int t = 0; t < len; t++) tokens[t] = in.readUnsignedByte();
            short[] u2 = new short[len * 2];
            for (int t = 0; t < len * 2; t++) u2[t] = in.readShort();
            float[] geo = new float[GEO];
            for (int g = 0; g < GEO; g++) geo[g] = dequantGeo(in.readByte());
            double[] feat = new double[FEATURES];
            for (int j = 0; j < FEATURES; j++) feat[j] = in.readFloat();
            list.add(new Proto(tokens, u2, geo, feat, label));
        }
        return new MemoryBank(capacity, list);
    }

    private static int quantGeo(float v) {
        return (int) Math.round(Math.max(-3.9f, Math.min(3.9f, v)) * 32.0) & 0xFF;
    }

    private static float dequantGeo(byte b) {
        return b / 32.0f;
    }
}
