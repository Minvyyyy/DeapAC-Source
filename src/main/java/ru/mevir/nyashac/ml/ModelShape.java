package ru.mevir.nyashac.ml;

public final class ModelShape {

    public static final int VOCAB_SIZE = 64;

    public static final ModelShape MINI = new ModelShape(VOCAB_SIZE, 12, 24, 12, 10, 16, 16);

    public static final ModelShape PRO = new ModelShape(VOCAB_SIZE, 16, 32, 16, 20, 24, 24);

    public final int vocab, c1, c2, ht, hb, fh, dh;

    public ModelShape(int vocab, int c1, int c2, int ht, int hb, int fh, int dh) {
        this.vocab = vocab;
        this.c1 = c1;
        this.c2 = c2;
        this.ht = ht;
        this.hb = hb;
        this.fh = fh;
        this.dh = dh;
    }

    public int pooled() {
        return c2 * 2 + ht + hb + fh;
    }

    public long parameterCount() {
        int in = pooled();
        return (long) c1 * HybridNeuralModel.CHANNELS * HybridNeuralModel.K + c1
                + (long) c2 * c1 * HybridNeuralModel.K + c2
                + (long) vocab * ht + ht
                + (long) hb * HybridNeuralModel.HB_BINS + hb
                + (long) HybridNeuralModel.FEATURE_COUNT * fh + fh
                + (long) dh * in + dh + dh + 1;
    }

    @Override
    public String toString() {
        return String.format("V%d C%d→%d H%d G%d F%d D%d", vocab, c1, c2, ht, hb, fh, dh);
    }
}
