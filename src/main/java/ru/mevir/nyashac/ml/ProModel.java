package ru.mevir.nyashac.ml;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;

public class ProModel implements BaseNeuralModel {

    public static final int SEQ_LEN = HybridNeuralModel.SEQ_LEN;
    public static final int CHANNELS = HybridNeuralModel.CHANNELS;
    public static final int IN_FEATURE_COUNT = HybridNeuralModel.FEATURE_COUNT;
    public static final int FEATURE_COUNT = IN_FEATURE_COUNT;

    public static final int FORMAT_VERSION = 7;
    public static final int MAGIC = 0x50524F37;

    static final int K1A = 3;
    static final int K1B = 5;
    static final int DIL1B = 2;
    static final int K2 = 5;
    static final int STRIDE = 2;
    static final int HB_BINS = 64;

    private static final double LEAKY_ALPHA = 0.05;
    private static final double Z_CLIP = 4.0;
    private static final double OUTLIER_Z = 6.0;
    private static final double OUTLIER_RATIO = 0.25;
    private static final double TEMPERATURE = 1.5;
    private static final double MAX_PROB = 1.0;
    private static final double MIN_PROB = 0.0;
    private static final double LABEL_SMOOTHING = 0.03;

    private static final double HOLDOUT_FRACTION = 0.15;
    private static final int MIN_EPOCHS = 30;
    private static final int BATCH = 16;
    private static final int WARMUP_MIN = 5;
    private static final int WARMUP_MAX = 20;

    private static final int RECALL_EVERY = 30;
    private static final int RECALL_BATCH = 8;
    private static final int RECALL_CAPACITY = 256;
    private static final double RECALL_LR_SCALE = 0.35;

    private static final double U_QUANT = 512.0;
    private static final double GEO_QUANT = 32.0;
    private static final double[][] ZERO_SEQ = new double[SEQ_LEN][CHANNELS];

    final int V, C1, C2, HT, HB, FH, DH;
    final int L1, L2, POOL, IN_DIM;
    private final int kind;
    private final String modelName;

    private double[] w1a, b1a;
    private double[] w1b, b1b;
    private double[] w2, b2;
    private double[] wgGate, bgGate;
    private double[] wa;
    private double ba = 0.0;
    private double[] wh, bh;
    private double[] wg, bg;
    private double[] wf, bf;
    private double[] w3, b3;
    private double[] w4;
    private double b4 = 0.0;
    private double[] wfb;
    private double bB = 0.0;
    private double wSeq = 0.65;

    private transient double[] mw1a, vw1a, mb1a, vb1a, mw1b, vw1b, mb1b, vb1b;
    private transient double[] mw2, vw2, mb2, vb2, mwgG, vwgG, mbgG, vbgG;
    private transient double[] mwa, vwa, mwh, vwh, mbh, vbh, mwg, vwg, mbg, vbg;
    private transient double[] mwf, vwf, mbf, vbf, mw3, vw3, mb3, vb3, mw4, vw4, mwfb, vwfb;
    private transient double mba, vba, mb4, vb4, mbB, vbB, mwS, vwS;
    private transient int adamT = 0;

    private transient double[] sW1a, sB1a, sW1b, sB1b, sW2, sB2, sWgG, sBgG, sWa;
    private transient double[] sWh, sBh, sWg, sBg, sWf, sBf, sW3, sB3, sW4, sWfb;
    private transient double sBa, sB4, sBB, sWSeq;

    private final double[] mean = new double[CHANNELS];
    private final double[] scale = new double[CHANNELS];
    private final double[] fmean = new double[FEATURE_COUNT];
    private final double[] fstd = new double[FEATURE_COUNT];
    private boolean hasNorm = false;
    private boolean seqTrained = false;
    private boolean trained = false;
    private double lastLoss = 0;
    private double lastAcc = 0;
    private int recallStepsDone = 0;
    private double guardRatio = OUTLIER_RATIO;
    private double calibOffset = 0;

    private final TickTokenizer tokenizer;
    private MemoryBank bank;

    private transient double[][] cX, cA1, cA2, cGate, cHRec;
    private transient double[] cAttAlpha, cG, cHist, cBigram, cHH, cHB, cF, cHF, cH;
    private transient int[] cArgmax;
    private transient double cP;

    public ProModel() {
        this(ModelShape.PRO);
    }

    public ProModel(ModelShape shape) {
        this("Pro", MAGIC, shape.vocab, shape.c1, shape.c2, shape.ht, shape.hb, shape.fh, shape.dh);
    }

    protected ProModel(String modelName, int kind, int vocab, int c1, int c2, int ht, int hb, int fh, int dh) {
        this.modelName = modelName;
        this.kind = kind;
        this.V = vocab;
        this.C1 = c1;
        this.C2 = c2;
        this.HT = ht;
        this.HB = hb;
        this.FH = fh;
        this.DH = dh;
        this.L1 = SEQ_LEN / STRIDE;
        this.L2 = L1 / STRIDE;
        this.POOL = c2 * 3;
        this.IN_DIM = POOL + ht + hb + fh;
        this.tokenizer = new TickTokenizer(vocab);
        this.bank = new MemoryBank(RECALL_CAPACITY);

        w1a = new double[C1 * CHANNELS * K1A]; b1a = new double[C1];
        w1b = new double[C1 * CHANNELS * K1B]; b1b = new double[C1];
        w2 = new double[C2 * (2 * C1) * K2];   b2 = new double[C2];
        wgGate = new double[C2 * C2];          bgGate = new double[C2];
        wa = new double[C2];
        wh = new double[V * HT];               bh = new double[HT];
        wg = new double[HB * HB_BINS];         bg = new double[HB];
        wf = new double[FEATURE_COUNT * FH];   bf = new double[FH];
        w3 = new double[DH * IN_DIM];          b3 = new double[DH];
        w4 = new double[DH];
        wfb = new double[FEATURE_COUNT];

        Random rng = new Random(20261127L);
        heInit(w1a, CHANNELS * K1A, rng);
        heInit(w1b, CHANNELS * K1B, rng);
        heInit(w2, (2 * C1) * K2, rng);
        heInit(wgGate, C2, rng);
        Arrays.fill(bgGate, -1.0);
        double sa = Math.sqrt(1.0 / C2);
        for (int i = 0; i < C2; i++) wa[i] = rng.nextGaussian() * sa;
        heInit(wh, V, rng);
        heInit(wg, HB_BINS, rng);
        heInit(wf, FEATURE_COUNT, rng);
        heInit(w3, IN_DIM, rng);
        double s4 = Math.sqrt(2.0 / DH);
        for (int i = 0; i < DH; i++) w4[i] = rng.nextGaussian() * s4;
        double sf = Math.sqrt(1.0 / FEATURE_COUNT);
        for (int i = 0; i < FEATURE_COUNT; i++) wfb[i] = rng.nextGaussian() * sf;

        Arrays.fill(scale, 1.0);
        Arrays.fill(fstd, 1.0);
    }

    private static void heInit(double[] w, int fanIn, Random rng) {
        double sc = Math.sqrt(2.0 / Math.max(1, fanIn));
        for (int i = 0; i < w.length; i++) w[i] = rng.nextGaussian() * sc;
    }

    @Override public String getName() { return modelName; }
    @Override public int getSeqLength() { return SEQ_LEN; }
    @Override public boolean isTrained() { return trained; }
    @Override public double getLastLoss() { return lastLoss; }
    @Override public double getLastAcc() { return lastAcc; }
    public int getRecallSteps() { return recallStepsDone; }
    public int getMemorySize() { return bank == null ? 0 : bank.size(); }
    public int getTokenizerSize() { return V * 2; }

    public void inheritMemory(ProModel other) {
        if (other == null) return;
        if (other.hasNorm) {
            System.arraycopy(other.mean, 0, mean, 0, CHANNELS);
            System.arraycopy(other.scale, 0, scale, 0, CHANNELS);
            System.arraycopy(other.fmean, 0, fmean, 0, FEATURE_COUNT);
            System.arraycopy(other.fstd, 0, fstd, 0, FEATURE_COUNT);
            hasNorm = true;
            seqTrained = other.seqTrained;
        }
        tokenizer.copyFrom(other.tokenizer);
        bank = MemoryBank.copyOf(other.bank, RECALL_CAPACITY);
        guardRatio = other.guardRatio;
        calibOffset = other.calibOffset;
    }

    @Override
    public int getParameterCount() {
        return w1a.length + b1a.length + w1b.length + b1b.length
                + w2.length + b2.length + wgGate.length + bgGate.length
                + wa.length + 1 + wh.length + bh.length + wg.length + bg.length
                + wf.length + bf.length + w3.length + b3.length + w4.length + 1
                + wfb.length + 2;
    }

    public static double[][] expandToProChannels(double[][] rawSeq) {
        double[][] out = new double[SEQ_LEN][CHANNELS];
        if (rawSeq == null || rawSeq.length == 0) return out;
        int n = Math.min(SEQ_LEN, rawSeq.length);
        int srcOff = rawSeq.length - n;
        int dstOff = SEQ_LEN - n;
        for (int i = 0; i < n; i++) {
            double[] src = rawSeq[srcOff + i];
            if (src == null) continue;
            for (int c = 0; c < CHANNELS; c++) {
                out[dstOff + i][c] = c < src.length ? src[c] : 0.0;
            }
        }
        return out;
    }

    public static double[] expandFeatures(double[] baseFeatures, double[][] proSeq) {
        double[] out = new double[FEATURE_COUNT];
        if (baseFeatures != null) {
            System.arraycopy(baseFeatures, 0, out, 0, Math.min(FEATURE_COUNT, baseFeatures.length));
        }
        return out;
    }

    private static final class Tok {
        final byte[] tok = new byte[SEQ_LEN];
        final short[] u2 = new short[SEQ_LEN * 2];
        final byte[] ugeo = new byte[SEQ_LEN * (CHANNELS - 2)];
        final int firstLive;
        double outlier;

        Tok(int firstLive) {
            this.firstLive = firstLive;
        }
    }

    private Tok encode(double[][] seq) {
        double[][] proSeq = expandToProChannels(seq);
        int firstNonZero = 0;
        while (firstNonZero < SEQ_LEN && proSeq[firstNonZero][0] == 0 && proSeq[firstNonZero][1] == 0 && proSeq[firstNonZero][4] == 0) {
            firstNonZero++;
        }
        Tok w = new Tok(firstNonZero >= SEQ_LEN ? SEQ_LEN - 1 : firstNonZero);

        int live = 0, out = 0;
        for (int t = 0; t < SEQ_LEN; t++) {
            for (int c = 0; c < CHANNELS; c++) {
                double sc = scale[c] > 0 ? scale[c] : 1.0;
                double z = (proSeq[t][c] - mean[c]) / sc;
                if (c < 2 && t >= w.firstLive) {
                    live++;
                    if (Math.abs(z) > OUTLIER_Z) out++;
                }
                double clipped = Math.max(-Z_CLIP, Math.min(Z_CLIP, z));
                if (c < 2) {
                    w.u2[t * 2 + c] = (short) Math.round(clipped * U_QUANT);
                } else {
                    double q = Math.max(-3.9, Math.min(3.9, clipped));
                    w.ugeo[t * (CHANNELS - 2) + (c - 2)] = (byte) Math.round(q * GEO_QUANT);
                }
            }
        }
        w.outlier = live == 0 ? 0.0 : (double) out / live;
        for (int t = 0; t < SEQ_LEN; t++) {
            w.tok[t] = (byte) tokenizer.nearest(w.u2[t * 2] / U_QUANT, w.u2[t * 2 + 1] / U_QUANT);
        }
        return w;
    }

    private void materialise(Tok w) {
        if (cX == null) cX = new double[SEQ_LEN][CHANNELS];
        if (cHist == null) cHist = new double[V];
        if (cBigram == null) cBigram = new double[HB_BINS];
        Arrays.fill(cHist, 0.0);
        Arrays.fill(cBigram, 0.0);
        int live = Math.max(1, SEQ_LEN - w.firstLive);
        for (int t = 0; t < SEQ_LEN; t++) {
            cX[t][0] = w.u2[t * 2] / U_QUANT;
            cX[t][1] = w.u2[t * 2 + 1] / U_QUANT;
            for (int c = 2; c < CHANNELS; c++) {
                cX[t][c] = w.ugeo[t * (CHANNELS - 2) + (c - 2)] / GEO_QUANT;
            }
            if (t >= w.firstLive) cHist[w.tok[t] & 0xFF] += 1.0 / live;
        }
        int pairs = 0;
        for (int t = w.firstLive + 1; t < SEQ_LEN; t++) {
            int a = w.tok[t - 1] & 0xFF;
            int b = w.tok[t] & 0xFF;
            int h = Math.floorMod(a * 73856093 ^ b * 19349663, HB_BINS);
            cBigram[h] += 1.0;
            pairs++;
        }
        if (pairs > 0) for (int b = 0; b < HB_BINS; b++) cBigram[b] /= pairs;
    }

    private double[] normaliseFeatures(double[] raw64) {
        double[] f = new double[FEATURE_COUNT];
        for (int i = 0; i < FEATURE_COUNT; i++) {
            double v = raw64 != null && i < raw64.length ? raw64[i] : 0.0;
            double z = (v - fmean[i]) / (fstd[i] > 0 ? fstd[i] : 1.0);
            f[i] = Math.max(-Z_CLIP, Math.min(Z_CLIP, z));
        }
        return f;
    }

    @Override
    public double predict(double[] rawFeatures) {
        return predictSequence(ZERO_SEQ, rawFeatures);
    }

    @Override
    public synchronized double predictSequence(double[][] seq, double[] features) {
        if (!trained || !hasNorm || features == null) return -1.0;
        double[][] proSeq = (!seqTrained || seq == null || seq.length == 0) ? ZERO_SEQ : expandToProChannels(seq);
        Tok w = encode(proSeq);
        if (seqTrained && w.outlier > guardRatio) return -1.0;
        double[] fullFeat = expandFeatures(features, proSeq);
        double p = forward(w, normaliseFeatures(fullFeat));
        if (calibOffset != 0) {
            double q = Math.min(1 - 1e-6, Math.max(1e-6, p));
            double z = Math.log(q / (1 - q)) - calibOffset;
            p = 1.0 / (1.0 + Math.exp(-z));
        }
        return Math.min(MAX_PROB, Math.max(MIN_PROB, p));
    }

    private double forward(Tok win, double[] f) {
        materialise(win);
        double[][] x = cX;
        cF = f;

        double[][] a1 = new double[L1][2 * C1];
        for (int t = 0; t < L1; t++) {
            int center = t * STRIDE;
            for (int c1 = 0; c1 < C1; c1++) {
                double sa = b1a[c1];
                int baBase = c1 * CHANNELS * K1A;
                for (int k = 0; k < K1A; k++) {
                    int p = center + k - 1;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    int wb = baBase + k;
                    for (int c = 0; c < CHANNELS; c++) sa += x[p][c] * w1a[wb + c * K1A];
                }
                a1[t][c1] = leaky(sa);

                double sb = b1b[c1];
                int bbBase = c1 * CHANNELS * K1B;
                for (int k = 0; k < K1B; k++) {
                    int p = center + (k - 2) * DIL1B;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    int wb = bbBase + k;
                    for (int c = 0; c < CHANNELS; c++) sb += x[p][c] * w1b[wb + c * K1B];
                }
                a1[t][C1 + c1] = leaky(sb);
            }
        }
        cA1 = a1;

        double[][] a2 = new double[L2][C2];
        int inC2 = 2 * C1;
        for (int t = 0; t < L2; t++) {
            int base = t * STRIDE - 2;
            for (int c2 = 0; c2 < C2; c2++) {
                double s = b2[c2];
                int fbase = c2 * inC2 * K2;
                for (int k = 0; k < K2; k++) {
                    int p = base + k;
                    if (p < 0 || p >= L1) continue;
                    for (int c1 = 0; c1 < inC2; c1++) {
                        s += a1[p][c1] * w2[fbase + c1 * K2 + k];
                    }
                }
                a2[t][c2] = leaky(s);
            }
        }
        cA2 = a2;

        double[][] gates = new double[L2][C2];
        double[][] hRec = new double[L2][C2];
        for (int t = 0; t < L2; t++) {
            for (int c2 = 0; c2 < C2; c2++) {
                double sg = bgGate[c2];
                int gBase = c2 * C2;
                for (int j = 0; j < C2; j++) sg += a2[t][j] * wgGate[gBase + j];
                double z = sigmoid(sg);
                gates[t][c2] = z;
                double prev = (t == 0) ? 0.0 : hRec[t - 1][c2];
                hRec[t][c2] = z * prev + (1.0 - z) * a2[t][c2];
            }
        }
        cGate = gates;
        cHRec = hRec;

        double[] scores = new double[L2];
        double maxSc = -Double.MAX_VALUE;
        double scaleAtt = Math.sqrt(Math.max(1.0, C2));
        for (int t = 0; t < L2; t++) {
            double sc = ba;
            for (int c2 = 0; c2 < C2; c2++) sc += hRec[t][c2] * wa[c2];
            sc /= scaleAtt;
            scores[t] = sc;
            if (sc > maxSc) maxSc = sc;
        }
        double[] alpha = new double[L2];
        double sumExp = 0.0;
        for (int t = 0; t < L2; t++) {
            alpha[t] = Math.exp(Math.max(-30.0, scores[t] - maxSc));
            sumExp += alpha[t];
        }
        if (sumExp > 0) for (int t = 0; t < L2; t++) alpha[t] /= sumExp;
        cAttAlpha = alpha;

        double[] g = new double[POOL];
        int[] argmax = new int[C2];
        for (int c2 = 0; c2 < C2; c2++) {
            double attSum = 0.0, meanSum = 0.0, best = -Double.MAX_VALUE;
            int bi = 0;
            for (int t = 0; t < L2; t++) {
                double v = hRec[t][c2];
                attSum += alpha[t] * v;
                meanSum += v;
                if (v > best) { best = v; bi = t; }
            }
            g[c2] = attSum;
            g[C2 + c2] = meanSum / L2;
            g[2 * C2 + c2] = best;
            argmax[c2] = bi;
        }
        cG = g;
        cArgmax = argmax;

        double[] hh = new double[HT];
        for (int j = 0; j < HT; j++) {
            double s = bh[j];
            for (int v = 0; v < V; v++) {
                double hVal = cHist[v];
                if (hVal != 0) s += hVal * wh[v * HT + j];
            }
            hh[j] = leaky(s);
        }
        cHH = hh;

        double[] hb = new double[HB];
        for (int j = 0; j < HB; j++) {
            double s = bg[j];
            for (int b = 0; b < HB_BINS; b++) {
                double cb = cBigram[b];
                if (cb != 0) s += cb * wg[b * HB + j];
            }
            hb[j] = leaky(s);
        }
        cHB = hb;

        double[] hf = new double[FH];
        for (int j = 0; j < FH; j++) {
            double s = bf[j];
            for (int i = 0; i < FEATURE_COUNT; i++) s += f[i] * wf[i * FH + j];
            hf[j] = leaky(s);
        }
        cHF = hf;

        double[] h = new double[DH];
        for (int d = 0; d < DH; d++) {
            double s = b3[d];
            int base = d * IN_DIM;
            for (int j = 0; j < IN_DIM; j++) s += catValue(j) * w3[base + j];
            h[d] = leaky(s);
        }
        cH = h;

        double z = b4;
        for (int d = 0; d < DH; d++) z += h[d] * w4[d];
        double zb = bB;
        for (int i = 0; i < FEATURE_COUNT; i++) zb += f[i] * wfb[i];

        cP = sigmoid((zb + wSeq * z) / TEMPERATURE);
        return cP;
    }

    private double catValue(int j) {
        if (j < POOL) return cG[j];
        int k = j - POOL;
        if (k < HT) return cHH[k];
        k -= HT;
        if (k < HB) return cHB[k];
        return cHF[k - HB];
    }

    private final class Grads {
        final double[] gw1a = new double[w1a.length], gb1a = new double[b1a.length];
        final double[] gw1b = new double[w1b.length], gb1b = new double[b1b.length];
        final double[] gw2 = new double[w2.length], gb2 = new double[b2.length];
        final double[] gwgG = new double[wgGate.length], gbgG = new double[bgGate.length];
        final double[] gwa = new double[wa.length];
        final double[] gwh = new double[wh.length], gbh = new double[bh.length];
        final double[] gwg = new double[wg.length], gbg = new double[bg.length];
        final double[] gwf = new double[wf.length], gbf = new double[bf.length];
        final double[] gw3 = new double[w3.length], gb3 = new double[b3.length];
        final double[] gw4 = new double[w4.length], gwfb = new double[wfb.length];
        double gba = 0, gb4 = 0, gbB = 0, gwSeq = 0;

        void clear() {
            Arrays.fill(gw1a, 0); Arrays.fill(gb1a, 0);
            Arrays.fill(gw1b, 0); Arrays.fill(gb1b, 0);
            Arrays.fill(gw2, 0); Arrays.fill(gb2, 0);
            Arrays.fill(gwgG, 0); Arrays.fill(gbgG, 0);
            Arrays.fill(gwa, 0); gba = 0;
            Arrays.fill(gwh, 0); Arrays.fill(gbh, 0);
            Arrays.fill(gwg, 0); Arrays.fill(gbg, 0);
            Arrays.fill(gwf, 0); Arrays.fill(gbf, 0);
            Arrays.fill(gw3, 0); Arrays.fill(gb3, 0);
            Arrays.fill(gw4, 0); Arrays.fill(gwfb, 0);
            gb4 = 0; gbB = 0; gwSeq = 0;
        }
    }

    private void backward(double dz, Grads g) {
        double dzb = dz;
        g.gbB += dzb;
        for (int i = 0; i < FEATURE_COUNT; i++) g.gwfb[i] += dzb * cF[i];

        double zVal = b4;
        for (int d = 0; d < DH; d++) zVal += cH[d] * w4[d];
        g.gwSeq += dz * zVal;

        double dzSeq = dz * wSeq;
        g.gb4 += dzSeq;
        double[] dH = new double[DH];
        for (int d = 0; d < DH; d++) {
            g.gw4[d] += dzSeq * cH[d];
            dH[d] = dzSeq * w4[d] * leakyDeriv(cH[d]);
        }

        double[] dCat = new double[IN_DIM];
        for (int d = 0; d < DH; d++) {
            double dh = dH[d];
            g.gb3[d] += dh;
            int base = d * IN_DIM;
            for (int j = 0; j < IN_DIM; j++) {
                g.gw3[base + j] += dh * catValue(j);
                dCat[j] += dh * w3[base + j];
            }
        }

        int off = POOL;
        for (int j = 0; j < HT; j++) {
            double dhh = dCat[off + j] * leakyDeriv(cHH[j]);
            g.gbh[j] += dhh;
            for (int v = 0; v < V; v++) {
                double hv = cHist[v];
                if (hv != 0) g.gwh[v * HT + j] += dhh * hv;
            }
        }
        off += HT;

        for (int j = 0; j < HB; j++) {
            double dhb = dCat[off + j] * leakyDeriv(cHB[j]);
            g.gbg[j] += dhb;
            for (int b = 0; b < HB_BINS; b++) {
                double cb = cBigram[b];
                if (cb != 0) g.gwg[b * HB + j] += dhb * cb;
            }
        }
        off += HB;

        for (int j = 0; j < FH; j++) {
            double dhf = dCat[off + j] * leakyDeriv(cHF[j]);
            g.gbf[j] += dhf;
            for (int i = 0; i < FEATURE_COUNT; i++) g.gwf[i * FH + j] += dhf * cF[i];
        }

        if (!seqTrained) return;

        double[][] dHRec = new double[L2][C2];
        double[] dAlpha = new double[L2];
        for (int t = 0; t < L2; t++) {
            double sumA = 0.0;
            for (int c2 = 0; c2 < C2; c2++) {
                sumA += dCat[c2] * cHRec[t][c2];
                dHRec[t][c2] += dCat[c2] * cAttAlpha[t] + dCat[C2 + c2] / L2;
            }
            dAlpha[t] = sumA;
        }
        for (int c2 = 0; c2 < C2; c2++) {
            dHRec[cArgmax[c2]][c2] += dCat[2 * C2 + c2];
        }

        double dotAlpha = 0.0;
        for (int t = 0; t < L2; t++) dotAlpha += cAttAlpha[t] * dAlpha[t];
        double scaleAtt = Math.sqrt(Math.max(1.0, C2));
        for (int t = 0; t < L2; t++) {
            double dScore = cAttAlpha[t] * (dAlpha[t] - dotAlpha) / scaleAtt;
            g.gba += dScore;
            for (int c2 = 0; c2 < C2; c2++) {
                g.gwa[c2] += dScore * cHRec[t][c2];
                dHRec[t][c2] += dScore * wa[c2];
            }
        }

        double[][] dA2 = new double[L2][C2];
        double[] dPrevH = new double[C2];
        for (int t = L2 - 1; t >= 0; t--) {
            for (int c2 = 0; c2 < C2; c2++) {
                double dh = dHRec[t][c2] + dPrevH[c2];
                double z = cGate[t][c2];
                double prev = (t == 0) ? 0.0 : cHRec[t - 1][c2];
                dPrevH[c2] = dh * z;
                double dRawA2 = dh * (1.0 - z);
                dA2[t][c2] += dRawA2;

                double dzGate = dh * (prev - cA2[t][c2]) * z * (1.0 - z);
                g.gbgG[c2] += dzGate;
                int gBase = c2 * C2;
                for (int j = 0; j < C2; j++) {
                    g.gwgG[gBase + j] += dzGate * cA2[t][j];
                    dA2[t][j] += dzGate * wgGate[gBase + j];
                }
            }
        }

        int inC2 = 2 * C1;
        double[][] dA1 = new double[L1][inC2];
        for (int t = 0; t < L2; t++) {
            int base = t * STRIDE - 2;
            for (int c2 = 0; c2 < C2; c2++) {
                double da2 = dA2[t][c2] * leakyDeriv(cA2[t][c2]);
                g.gb2[c2] += da2;
                int fbase = c2 * inC2 * K2;
                for (int k = 0; k < K2; k++) {
                    int p = base + k;
                    if (p < 0 || p >= L1) continue;
                    for (int c1 = 0; c1 < inC2; c1++) {
                        g.gw2[fbase + c1 * K2 + k] += da2 * cA1[p][c1];
                        dA1[p][c1] += da2 * w2[fbase + c1 * K2 + k];
                    }
                }
            }
        }

        for (int t = 0; t < L1; t++) {
            int center = t * STRIDE;
            for (int c1 = 0; c1 < C1; c1++) {
                double da = dA1[t][c1] * leakyDeriv(cA1[t][c1]);
                g.gb1a[c1] += da;
                int baBase = c1 * CHANNELS * K1A;
                for (int k = 0; k < K1A; k++) {
                    int p = center + k - 1;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    int wb = baBase + k;
                    for (int c = 0; c < CHANNELS; c++) g.gw1a[wb + c * K1A] += da * cX[p][c];
                }

                double db = dA1[t][C1 + c1] * leakyDeriv(cA1[t][C1 + c1]);
                g.gb1b[c1] += db;
                int bbBase = c1 * CHANNELS * K1B;
                for (int k = 0; k < K1B; k++) {
                    int p = center + (k - 2) * DIL1B;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    int wb = bbBase + k;
                    for (int c = 0; c < CHANNELS; c++) g.gw1b[wb + c * K1B] += db * cX[p][c];
                }
            }
        }
    }

    private void initAdam() {
        mw1a = new double[w1a.length]; vw1a = new double[w1a.length];
        mb1a = new double[b1a.length]; vb1a = new double[b1a.length];
        mw1b = new double[w1b.length]; vw1b = new double[w1b.length];
        mb1b = new double[b1b.length]; vb1b = new double[b1b.length];
        mw2 = new double[w2.length]; vw2 = new double[w2.length];
        mb2 = new double[b2.length]; vb2 = new double[b2.length];
        mwgG = new double[wgGate.length]; vwgG = new double[wgGate.length];
        mbgG = new double[bgGate.length]; vbgG = new double[bgGate.length];
        mwa = new double[wa.length]; vwa = new double[wa.length];
        mwh = new double[wh.length]; vwh = new double[wh.length];
        mbh = new double[bh.length]; vbh = new double[bh.length];
        mwg = new double[wg.length]; vwg = new double[wg.length];
        mbg = new double[bg.length]; vbg = new double[bg.length];
        mwf = new double[wf.length]; vwf = new double[wf.length];
        mbf = new double[bf.length]; vbf = new double[bf.length];
        mw3 = new double[w3.length]; vw3 = new double[w3.length];
        mb3 = new double[b3.length]; vb3 = new double[b3.length];
        mw4 = new double[w4.length]; vw4 = new double[w4.length];
        mwfb = new double[wfb.length]; vwfb = new double[wfb.length];
        mba = 0; vba = 0; mb4 = 0; vb4 = 0; mbB = 0; vbB = 0; mwS = 0; vwS = 0;
        adamT = 0;
    }

    private void stepAdam(Grads g, int n, double lr, double wd) {
        adamT++;
        double bc1 = 1.0 - Math.pow(0.9, adamT);
        double bc2 = 1.0 - Math.pow(0.999, adamT);
        double scaleG = 1.0 / Math.max(1, n);

        adamArr(w1a, g.gw1a, mw1a, vw1a, scaleG, lr, wd, bc1, bc2);
        adamBias(b1a, g.gb1a, mb1a, vb1a, scaleG, lr, bc1, bc2);
        adamArr(w1b, g.gw1b, mw1b, vw1b, scaleG, lr, wd, bc1, bc2);
        adamBias(b1b, g.gb1b, mb1b, vb1b, scaleG, lr, bc1, bc2);
        adamArr(w2, g.gw2, mw2, vw2, scaleG, lr, wd, bc1, bc2);
        adamBias(b2, g.gb2, mb2, vb2, scaleG, lr, bc1, bc2);
        adamArr(wgGate, g.gwgG, mwgG, vwgG, scaleG, lr, wd, bc1, bc2);
        adamBias(bgGate, g.gbgG, mbgG, vbgG, scaleG, lr, bc1, bc2);
        adamArr(wa, g.gwa, mwa, vwa, scaleG, lr, wd, bc1, bc2);
        adamArr(wh, g.gwh, mwh, vwh, scaleG, lr, wd, bc1, bc2);
        adamBias(bh, g.gbh, mbh, vbh, scaleG, lr, bc1, bc2);
        adamArr(wg, g.gwg, mwg, vwg, scaleG, lr, wd, bc1, bc2);
        adamBias(bg, g.gbg, mbg, vbg, scaleG, lr, bc1, bc2);
        adamArr(wf, g.gwf, mwf, vwf, scaleG, lr, wd, bc1, bc2);
        adamBias(bf, g.gbf, mbf, vbf, scaleG, lr, bc1, bc2);
        adamArr(w3, g.gw3, mw3, vw3, scaleG, lr, wd, bc1, bc2);
        adamBias(b3, g.gb3, mb3, vb3, scaleG, lr, bc1, bc2);
        adamArr(w4, g.gw4, mw4, vw4, scaleG, lr, wd, bc1, bc2);
        adamArr(wfb, g.gwfb, mwfb, vwfb, scaleG, lr, wd, bc1, bc2);

        double gba = g.gba * scaleG; mba = 0.9 * mba + 0.1 * gba; vba = 0.999 * vba + 0.001 * gba * gba;
        ba -= lr * (mba / bc1) / (Math.sqrt(vba / bc2) + 1e-8);

        double gb4 = g.gb4 * scaleG; mb4 = 0.9 * mb4 + 0.1 * gb4; vb4 = 0.999 * vb4 + 0.001 * gb4 * gb4;
        b4 -= lr * (mb4 / bc1) / (Math.sqrt(vb4 / bc2) + 1e-8);

        double gbB = g.gbB * scaleG; mbB = 0.9 * mbB + 0.1 * gbB; vbB = 0.999 * vbB + 0.001 * gbB * gbB;
        bB -= lr * (mbB / bc1) / (Math.sqrt(vbB / bc2) + 1e-8);

        double gwS = g.gwSeq * scaleG; mwS = 0.9 * mwS + 0.1 * gwS; vwS = 0.999 * vwS + 0.001 * gwS * gwS;
        wSeq = Math.max(0.0, Math.min(2.5, wSeq - lr * (mwS / bc1) / (Math.sqrt(vwS / bc2) + 1e-8)));
    }

    private static void adamArr(double[] w, double[] grad, double[] m, double[] v,
                                double scaleG, double lr, double wd, double bc1, double bc2) {
        for (int i = 0; i < w.length; i++) {
            double gi = grad[i] * scaleG + wd * w[i];
            m[i] = 0.9 * m[i] + 0.1 * gi;
            v[i] = 0.999 * v[i] + 0.001 * gi * gi;
            w[i] -= lr * (m[i] / bc1) / (Math.sqrt(v[i] / bc2) + 1e-8);
        }
    }

    private static void adamBias(double[] b, double[] grad, double[] m, double[] v,
                                 double scaleG, double lr, double bc1, double bc2) {
        for (int i = 0; i < b.length; i++) {
            double gi = grad[i] * scaleG;
            m[i] = 0.9 * m[i] + 0.1 * gi;
            v[i] = 0.999 * v[i] + 0.001 * gi * gi;
            b[i] -= lr * (m[i] / bc1) / (Math.sqrt(v[i] / bc2) + 1e-8);
        }
    }

    private void snapshot() {
        sW1a = w1a.clone(); sB1a = b1a.clone(); sW1b = w1b.clone(); sB1b = b1b.clone();
        sW2 = w2.clone(); sB2 = b2.clone(); sWgG = wgGate.clone(); sBgG = bgGate.clone();
        sWa = wa.clone(); sBa = ba;
        sWh = wh.clone(); sBh = bh.clone(); sWg = wg.clone(); sBg = bg.clone();
        sWf = wf.clone(); sBf = bf.clone(); sW3 = w3.clone(); sB3 = b3.clone();
        sW4 = w4.clone(); sB4 = b4; sWfb = wfb.clone(); sBB = bB; sWSeq = wSeq;
    }

    private void restoreSnapshot() {
        if (sW1a == null) return;
        System.arraycopy(sW1a, 0, w1a, 0, w1a.length); System.arraycopy(sB1a, 0, b1a, 0, b1a.length);
        System.arraycopy(sW1b, 0, w1b, 0, w1b.length); System.arraycopy(sB1b, 0, b1b, 0, b1b.length);
        System.arraycopy(sW2, 0, w2, 0, w2.length); System.arraycopy(sB2, 0, b2, 0, b2.length);
        System.arraycopy(sWgG, 0, wgGate, 0, wgGate.length); System.arraycopy(sBgG, 0, bgGate, 0, bgGate.length);
        System.arraycopy(sWa, 0, wa, 0, wa.length); ba = sBa;
        System.arraycopy(sWh, 0, wh, 0, wh.length); System.arraycopy(sBh, 0, bh, 0, bh.length);
        System.arraycopy(sWg, 0, wg, 0, wg.length); System.arraycopy(sBg, 0, bg, 0, bg.length);
        System.arraycopy(sWf, 0, wf, 0, wf.length); System.arraycopy(sBf, 0, bf, 0, bf.length);
        System.arraycopy(sW3, 0, w3, 0, w3.length); System.arraycopy(sB3, 0, b3, 0, b3.length);
        System.arraycopy(sW4, 0, w4, 0, w4.length); b4 = sB4;
        System.arraycopy(sWfb, 0, wfb, 0, wfb.length); bB = sBB; wSeq = sWSeq;
    }

    @Override
    public TrainResult train(double[][] features, int[] labels, int epochs, double lr,
                             double weightDecay, TrainingCallback callback, BooleanSupplier shouldStop) {
        double[][][] zero = new double[features.length][SEQ_LEN][CHANNELS];
        return trainSequences(zero, features, labels, null, epochs, lr, weightDecay, callback, shouldStop);
    }

    @Override
    public TrainResult trainSequences(double[][][] seqs, double[][] features, int[] labels,
                                      int epochs, double lr, double weightDecay,
                                      TrainingCallback callback, BooleanSupplier shouldStop) {
        return trainSequences(seqs, features, labels, null, epochs, lr, weightDecay, callback, shouldStop);
    }

    public synchronized TrainResult trainSequences(double[][][] seqs, double[][] rawFeatures, int[] labels,
                                                   String[] groups, int epochs, double lr, double weightDecay,
                                                   TrainingCallback callback, BooleanSupplier shouldStop) {
        List<String> log = new ArrayList<>();
        int n = rawFeatures == null ? 0 : rawFeatures.length;
        if (n < 8 || seqs == null || seqs.length != n || labels == null || labels.length != n) {
            log.add("Недостаточно данных для обучения Pro.");
            return new TrainResult(0, 0, log);
        }

        double[][][] proSeqs = new double[n][][];
        double[][] fullFeats = new double[n][];
        for (int i = 0; i < n; i++) {
            proSeqs[i] = expandToProChannels(seqs[i]);
            fullFeats[i] = expandFeatures(rawFeatures[i], proSeqs[i]);
        }

        List<Integer> legitIdx = new ArrayList<>(), cheatIdx = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (labels[i] == 0) legitIdx.add(i); else cheatIdx.add(i);
        }
        if (legitIdx.isEmpty() || cheatIdx.isEmpty()) {
            log.add("Нужны оба класса (Legit и Cheat).");
            return new TrainResult(0, 0, log);
        }

        Random rng = new Random(42L);
        boolean[] isVal = splitValidation(n, labels, groups, rng);
        List<Integer> trList = new ArrayList<>(), vaList = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (isVal[i]) vaList.add(i); else trList.add(i);
        }
        int[] tr = trList.stream().mapToInt(Integer::intValue).toArray();
        int[] va = vaList.stream().mapToInt(Integer::intValue).toArray();

        if (va.length == 0) {
            log.add(String.format("§eРазбиение Pro: §f%d §7окон в train. §eМало независимых записей (нужно §f2+ §eфайла на каждый класс) — holdout отключён, Loss/Точность считаются по train.", tr.length));
        } else {
            int vaLegit = 0, vaCheat = 0;
            for (int i : va) { if (labels[i] == 0) vaLegit++; else vaCheat++; }
            log.add(String.format("§7Разбиение Pro (180 тиков): §f%d §7train / §f%d §7holdout (лег/чит §f%d§7/§f%d§7)",
                    tr.length, va.length, vaLegit, vaCheat));
        }

        if (!hasNorm) {
            fitNorm(proSeqs, fullFeats, tr);
            hasNorm = true;
            seqTrained = hasLiveMotion(proSeqs, tr);
            if (!tokenizer.isFitted()) tokenizer.grid(scale);
        }

        Tok[] trTok = new Tok[tr.length];
        double[][] trFeat = new double[tr.length][];
        int[] trLab = new int[tr.length];
        for (int i = 0; i < tr.length; i++) {
            int idx = tr[i];
            trTok[i] = encode(proSeqs[idx]);
            trFeat[i] = normaliseFeatures(fullFeats[idx]);
            trLab[i] = labels[idx];
        }

        Tok[] vaTok = new Tok[va.length];
        double[][] vaFeat = new double[va.length][];
        int[] vaLab = new int[va.length];
        for (int i = 0; i < va.length; i++) {
            int idx = va[i];
            vaTok[i] = encode(proSeqs[idx]);
            vaFeat[i] = normaliseFeatures(fullFeats[idx]);
            vaLab[i] = labels[idx];
        }

        if (seqTrained) calibrateGuard(trTok);

        int trLegit = 0, trCheat = 0;
        for (int l : trLab) { if (l == 0) trLegit++; else trCheat++; }
        double wLegit = (trLegit > 0 && trCheat > 0) ? (double) tr.length / (2.0 * trLegit) : 1.0;
        double wCheat = (trLegit > 0 && trCheat > 0) ? (double) tr.length / (2.0 * trCheat) : 1.0;

        initAdam();
        Grads g = new Grads();

        double bestVaLoss = Double.MAX_VALUE;
        int bestEpoch = 0;
        int patience = Math.max(15, epochs / 10);
        int noImprove = 0;
        int warmup = Math.max(WARMUP_MIN, Math.min(WARMUP_MAX, epochs / 10));
        int[] order = new int[tr.length];
        for (int i = 0; i < tr.length; i++) order[i] = i;

        double trLoss = 0, trAcc = 0, vaLoss = 0, vaAcc = 0;

        int reportEvery = Math.max(1, Math.min(25, epochs / 100));
        long lastReport = System.currentTimeMillis();

        for (int ep = 1; ep <= epochs; ep++) {
            if (shouldStop != null && shouldStop.getAsBoolean()) {
                log.add("§eОбучение Pro остановлено пользователем на эпохе " + ep);
                break;
            }
            shuffle(order, rng);
            double sumLoss = 0;
            int correct = 0;
            for (int off = 0; off < order.length; off += BATCH) {
                int end = Math.min(order.length, off + BATCH);
                g.clear();
                for (int bi = off; bi < end; bi++) {
                    int k = order[bi];
                    int lbl = trLab[k];
                    double target = lbl == 1 ? (1.0 - LABEL_SMOOTHING) : LABEL_SMOOTHING;
                    double cw = lbl == 0 ? wLegit : wCheat;
                    double p = forward(trTok[k], trFeat[k]);
                    sumLoss += bce(p, target) * cw;
                    if ((p >= 0.5) == (lbl == 1)) correct++;
                    backward(cw * (p - target) / TEMPERATURE, g);
                }
                stepAdam(g, end - off, lr, weightDecay);
                if (bank != null && bank.size() > 0 && (adamT % RECALL_EVERY == 0)) {
                    replayBatch(g, rng, lr * RECALL_LR_SCALE, weightDecay);
                }
            }
            trLoss = sumLoss / Math.max(1, order.length);
            trAcc = 100.0 * correct / Math.max(1, order.length);

            if (va.length > 0) {
                double vSum = 0;
                int vOk = 0;
                for (int i = 0; i < va.length; i++) {
                    double p = forward(vaTok[i], vaFeat[i]);
                    vSum += bce(p, vaLab[i] == 1 ? 1.0 : 0.0);
                    if ((p >= 0.5) == (vaLab[i] == 1)) vOk++;
                }
                vaLoss = vSum / va.length;
                vaAcc = 100.0 * vOk / va.length;
            } else {
                vaLoss = trLoss;
                vaAcc = trAcc;
            }

            if (ep <= warmup) {
                snapshot();
                bestVaLoss = vaLoss;
                bestEpoch = ep;
                noImprove = 0;
            } else if (vaLoss < bestVaLoss - 1e-4) {
                bestVaLoss = vaLoss;
                bestEpoch = ep;
                snapshot();
                noImprove = 0;
            } else {
                noImprove++;
            }

            boolean timeTick = (System.currentTimeMillis() - lastReport) >= 3000L;
            if (callback != null && (ep == 1 || ep % reportEvery == 0 || timeTick || ep == epochs)) {
                callback.onProgress(ep, epochs, vaLoss, vaAcc);
                lastReport = System.currentTimeMillis();
            }

            if (ep >= Math.max(MIN_EPOCHS, warmup + 5) && noImprove >= patience) {
                log.add(String.format("§7Early stopping Pro на эпохе %d (лучшая эпоха %d, val loss %.4f)", ep, bestEpoch, bestVaLoss));
                break;
            }
        }

        restoreSnapshot();
        trained = true;

        double finalTrLoss = 0, finalTrHits = 0;
        for (int k = 0; k < trTok.length; k++) {
            double p = forward(trTok[k], trFeat[k]);
            finalTrLoss += bce(p, trLab[k] == 1 ? 1.0 : 0.0);
            if ((p >= 0.5) == (trLab[k] == 1)) finalTrHits++;
        }
        finalTrLoss /= Math.max(1, trTok.length);
        double finalTrAcc = 100.0 * finalTrHits / Math.max(1, trTok.length);

        double finalVaLoss = finalTrLoss, finalVaAcc = finalTrAcc;
        if (vaTok.length > 0) {
            double s = 0;
            int ok = 0;
            for (int k = 0; k < vaTok.length; k++) {
                double p = forward(vaTok[k], vaFeat[k]);
                s += bce(p, vaLab[k] == 1 ? 1.0 : 0.0);
                if ((p >= 0.5) == (vaLab[k] == 1)) ok++;
            }
            finalVaLoss = s / vaTok.length;
            finalVaAcc = 100.0 * ok / vaTok.length;
        }
        calibOffset = calibrateLegitLogit(vaTok, vaFeat, vaLab);
        lastLoss = finalVaLoss;
        lastAcc = finalVaAcc;

        if (bank != null) {
            for (int i = 0; i < tr.length; i++) {
                Tok tok = trTok[i];
                bank.add(tok.tok, tok.u2, new float[MemoryBank.GEO], trFeat[i], trLab[i], rng);
            }
        }

        log.add(String.format("§aИтог Pro: лучшая эпоха %d, train loss %.4f / %.1f%%, holdout loss %.4f / %.1f%%, calib=%.3f",
                bestEpoch, finalTrLoss, finalTrAcc, finalVaLoss, finalVaAcc, calibOffset));
        return new TrainResult(lastLoss, lastAcc, log);
    }

    private void replayBatch(Grads g, Random rng, double lr, double wd) {
        if (bank == null || bank.size() == 0) return;
        g.clear();
        int replayed = 0;
        for (int i = 0; i < RECALL_BATCH; i++) {
            MemoryBank.Proto proto = bank.sample(rng);
            double[][] seq = seqFromProto(proto);
            double[] f = normaliseFeatures(expandFeatures(proto.features, seq));
            double p = forward(encode(seq), f);
            double target = proto.label == 1 ? (1.0 - LABEL_SMOOTHING) : LABEL_SMOOTHING;
            backward((p - target) / TEMPERATURE, g);
            replayed++;
        }
        if (replayed == 0) return;
        stepAdam(g, replayed, lr, wd);
        recallStepsDone++;
    }

    private static double[][] seqFromProto(MemoryBank.Proto proto) {
        double[][] seq = new double[SEQ_LEN][CHANNELS];
        for (int t = 0; t < SEQ_LEN; t++) {
            seq[t][0] = proto.u2[t * 2] / U_QUANT;
            seq[t][1] = proto.u2[t * 2 + 1] / U_QUANT;
        }
        return seq;
    }

    private double calibrateLegitLogit(Tok[] vaTok, double[][] vaFeat, int[] vaLab) {
        List<Double> legitLogits = new ArrayList<>();
        for (int i = 0; i < vaTok.length; i++) {
            if (vaLab[i] == 0) {
                double p = Math.min(1.0 - 1e-6, Math.max(1e-6, forward(vaTok[i], vaFeat[i])));
                legitLogits.add(Math.log(p / (1.0 - p)));
            }
        }
        if (legitLogits.size() < 4) return 0.0;
        Collections.sort(legitLogits);
        int idx = Math.min(legitLogits.size() - 1, (int) Math.floor(0.99 * (legitLogits.size() - 1)));
        double p99 = legitLogits.get(idx);
        double target65 = Math.log(0.65 / 0.35);
        return Math.max(0.0, p99 - target65);
    }

    private void calibrateGuard(Tok[] toks) {
        double[] out = new double[toks.length];
        for (int i = 0; i < toks.length; i++) out[i] = toks[i].outlier;
        Arrays.sort(out);
        int idx = Math.min(out.length - 1, (int) Math.floor(0.995 * (out.length - 1)));
        guardRatio = Math.max(OUTLIER_RATIO, Math.min(0.60, out[idx] + 0.05));
    }

    private static boolean hasLiveMotion(double[][][] seqs, int[] indices) {
        for (int idx : indices) {
            for (double[] row : seqs[idx]) {
                if (Math.abs(row[0]) > 1e-6 || Math.abs(row[1]) > 1e-6) return true;
            }
        }
        return false;
    }

    private void fitNorm(double[][][] seqs, double[][] feats, int[] indices) {
        for (int c = 0; c < CHANNELS; c++) {
            double s = 0, sq = 0;
            long cnt = 0;
            for (int idx : indices) {
                for (double[] row : seqs[idx]) {
                    s += row[c];
                    sq += row[c] * row[c];
                    cnt++;
                }
            }
            mean[c] = cnt > 0 ? s / cnt : 0.0;
            double var = cnt > 0 ? Math.max(1e-8, (sq / cnt) - mean[c] * mean[c]) : 1.0;
            scale[c] = Math.sqrt(var);
        }
        for (int i = 0; i < FEATURE_COUNT; i++) {
            double s = 0, sq = 0;
            for (int idx : indices) {
                double v = feats[idx][i];
                s += v;
                sq += v * v;
            }
            fmean[i] = indices.length > 0 ? s / indices.length : 0.0;
            double var = indices.length > 0 ? Math.max(1e-8, (sq / indices.length) - fmean[i] * fmean[i]) : 1.0;
            fstd[i] = Math.sqrt(var);
        }
    }

    private boolean[] splitValidation(int n, int[] labels, String[] groups, Random rng) {
        boolean[] isVal = new boolean[n];
        if (groups == null) {
            for (int c = 0; c <= 1; c++) {
                List<Integer> list = new ArrayList<>();
                for (int i = 0; i < n; i++) if (labels[i] == c) list.add(i);
                Collections.shuffle(list, rng);
                int k = Math.max(1, (int) Math.round(list.size() * HOLDOUT_FRACTION));
                if (list.size() - k < 2) k = Math.max(0, list.size() - 2);
                for (int i = 0; i < k; i++) isVal[list.get(i)] = true;
            }
            return isVal;
        }

        Map<String, List<Integer>> byGroup = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) byGroup.computeIfAbsent(groups[i], g -> new ArrayList<>()).add(i);

        List<String> legitGroups = new ArrayList<>(), cheatGroups = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> e : byGroup.entrySet()) {
            boolean cheat = labels[e.getValue().get(0)] == 1;
            (cheat ? cheatGroups : legitGroups).add(e.getKey());
        }
        Collections.shuffle(legitGroups, rng);
        Collections.shuffle(cheatGroups, rng);

        if (legitGroups.size() < 2 || cheatGroups.size() < 2) {
            return isVal;
        }

        int legitTotal = 0, cheatTotal = 0;
        for (int l : labels) { if (l == 0) legitTotal++; else cheatTotal++; }
        markGroupsForHoldout(byGroup, legitGroups, isVal, Math.max(1, (int) Math.round(legitTotal * HOLDOUT_FRACTION)));
        markGroupsForHoldout(byGroup, cheatGroups, isVal, Math.max(1, (int) Math.round(cheatTotal * HOLDOUT_FRACTION)));
        return isVal;
    }

    private static void markGroupsForHoldout(Map<String, List<Integer>> byGroup, List<String> keys,
                                             boolean[] isVal, int target) {
        int marked = 0;
        for (int i = 0; i < keys.size() - 1; i++) {
            if (marked > 0 && marked >= target) break;
            List<Integer> idxs = byGroup.get(keys.get(i));
            if (idxs == null || idxs.size() < 4) continue;
            for (int idx : idxs) isVal[idx] = true;
            marked += idxs.size();
        }
    }

    @Override
    public void save(File file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(file)))) {
            out.writeInt(FORMAT_VERSION);
            out.writeInt(kind);
            out.writeInt(SEQ_LEN);
            out.writeInt(CHANNELS);
            out.writeInt(FEATURE_COUNT);
            out.writeInt(V);
            out.writeInt(C1);
            out.writeInt(C2);
            out.writeInt(HT);
            out.writeInt(HB);
            out.writeInt(FH);
            out.writeInt(DH);
            out.writeBoolean(trained);
            out.writeDouble(lastLoss);
            out.writeDouble(lastAcc);
            out.writeBoolean(hasNorm);
            out.writeBoolean(seqTrained);
            out.writeInt(recallStepsDone);
            out.writeDouble(guardRatio);
            out.writeDouble(calibOffset);
            out.writeDouble(bB);
            out.writeDouble(wSeq);
            out.writeDouble(ba);
            writeArray(out, wfb);
            writeArray(out, mean);
            writeArray(out, scale);
            writeArray(out, fmean);
            writeArray(out, fstd);
            tokenizer.save(out);
            writeArray(out, w1a); writeArray(out, b1a);
            writeArray(out, w1b); writeArray(out, b1b);
            writeArray(out, w2);  writeArray(out, b2);
            writeArray(out, wgGate); writeArray(out, bgGate);
            writeArray(out, wa);
            writeArray(out, wh);  writeArray(out, bh);
            writeArray(out, wg);  writeArray(out, bg);
            writeArray(out, wf);  writeArray(out, bf);
            writeArray(out, w3);  writeArray(out, b3);
            writeArray(out, w4);
            out.writeDouble(b4);
            bank.save(out);
        }
    }

    public static ProModel load(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(file)))) {
            int version = in.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Incompatible Pro model version: v" + version);
            }
            int fileKind = in.readInt();
            if (fileKind != MAGIC) {
                throw new IOException("Not a Pro v7 model file");
            }
            int seq = in.readInt();
            int ch = in.readInt();
            int feats = in.readInt();
            if (seq != SEQ_LEN || ch != CHANNELS || feats != FEATURE_COUNT) {
                throw new IOException("Incompatible Pro layout: " + seq + "x" + ch + " f=" + feats);
            }
            ModelShape shape = new ModelShape(in.readInt(), in.readInt(), in.readInt(),
                    in.readInt(), in.readInt(), in.readInt(), in.readInt());
            ProModel m = new ProModel(shape);
            m.trained = in.readBoolean();
            m.lastLoss = in.readDouble();
            m.lastAcc = in.readDouble();
            m.hasNorm = in.readBoolean();
            m.seqTrained = in.readBoolean();
            m.recallStepsDone = in.readInt();
            m.guardRatio = in.readDouble();
            m.calibOffset = in.readDouble();
            m.bB = in.readDouble();
            m.wSeq = in.readDouble();
            m.ba = in.readDouble();
            readArray(in, m.wfb);
            readArray(in, m.mean);
            readArray(in, m.scale);
            readArray(in, m.fmean);
            readArray(in, m.fstd);
            m.tokenizer.load(in);
            readArray(in, m.w1a); readArray(in, m.b1a);
            readArray(in, m.w1b); readArray(in, m.b1b);
            readArray(in, m.w2);  readArray(in, m.b2);
            readArray(in, m.wgGate); readArray(in, m.bgGate);
            readArray(in, m.wa);
            readArray(in, m.wh);  readArray(in, m.bh);
            readArray(in, m.wg);  readArray(in, m.bg);
            readArray(in, m.wf);  readArray(in, m.bf);
            readArray(in, m.w3);  readArray(in, m.b3);
            readArray(in, m.w4);
            m.b4 = in.readDouble();
            m.bank = MemoryBank.load(in, RECALL_CAPACITY);
            return m;
        }
    }

    private static void writeArray(DataOutputStream out, double[] a) throws IOException {
        out.writeInt(a.length);
        for (double v : a) out.writeDouble(v);
    }

    private static void readArray(DataInputStream in, double[] a) throws IOException {
        int len = in.readInt();
        if (len != a.length) throw new IOException("Corrupt Pro model array size mismatch");
        for (int i = 0; i < len; i++) a[i] = in.readDouble();
    }

    private static double leaky(double v) { return v > 0 ? v : v * LEAKY_ALPHA; }
    private static double leakyDeriv(double a) { return a > 0 ? 1.0 : LEAKY_ALPHA; }
    private static double sigmoid(double z) {
        if (z > 40) return 1.0;
        if (z < -40) return 0.0;
        return 1.0 / (1.0 + Math.exp(-z));
    }
    private static double bce(double p, double t) {
        return -(t * Math.log(p + 1e-9) + (1.0 - t) * Math.log(1.0 - p + 1e-9));
    }
    private static void shuffle(int[] a, Random rng) {
        for (int i = a.length - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int tmp = a[i]; a[i] = a[j]; a[j] = tmp;
        }
    }
}
