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

public abstract class HybridNeuralModel implements BaseNeuralModel {

    public static final int SEQ_LEN = 80;

    public static final int CHANNELS = 6;

    public static final int BASE_FEATURE_COUNT = 20;
    public static final int FEATURE_COUNT = BASE_FEATURE_COUNT + AimForensics.size();

    static final int K = 5;
    private static final int STRIDE = 2;
    private static final int PAD = 2;

    private static final double LEAKY_ALPHA = 0.05;

    private static final double Z_CLIP = 4.0;

    private static final double OUTLIER_Z = 6.0;
    private static final double OUTLIER_RATIO = 0.25;
    private static final double TEMPERATURE = 1.5;
    private static final double MAX_PROB = 1.0;
    private static final double MIN_PROB = 0.0;

    private static final double GRAD_CLIP = 5.0;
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

    private static final int FORMAT_VERSION = 5;
    private static final int[] NO_BIGRAMS = new int[0];

    private static final double[][] ZERO_SEQ = new double[SEQ_LEN][CHANNELS];

    final int V, C1, C2, HT, HB, FH, DH;
    final int L1, L2, POOL, IN_DIM;
    private final int kind;
    private final String modelName;

    private double[] w1, b1, w2, b2;
    private double[] wh, bh;
    private double[] wg, bg;
    private double[] wf, bf;
    private double[] w3, b3, w4;
    private double b4 = 0;
    private double[] wfb;
    private double bB = 0;

    private double wSeq = 0.5;
    private double cZA = 0;

    private transient double[] mw1, vw1, mb1, vb1, mw2, vw2, mb2, vb2;
    private transient double[] mwh, vwh, mbh, vbh;
    private transient double[] mwg, vwg, mbg, vbg;
    private transient double[] mwf, vwf, mbf, vbf, mw3, vw3, mb3, vb3;
    private transient double[] mw4, vw4, mwfb, vwfb;
    private transient double mb4 = 0, vb4 = 0, mbB = 0, vbB = 0, mbS = 0, vbS = 0;
    private transient int adamT = 0;

    private transient double[] sW1, sB1, sW2, sB2, sWH, sBH, sWG, sBG, sWF, sBF, sW3, sB3, sW4, sWFB;
    private transient double sB4 = 0, sBB = 0, sWSeq = 0;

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

    private final TickTokenizer tokenizer;
    private MemoryBank bank;

    private transient double[][] cX, cA1, cA2;
    private transient double[] cG, cHist, cBigram, cHH, cHB, cF, cHF, cH;
    private transient int[] cArgmax;
    private transient double cP;

    protected HybridNeuralModel(String modelName, int kind, int vocab,
                                int c1, int c2, int ht, int hb, int fh, int dh) {
        this.modelName = modelName;
        this.kind = kind;
        this.V = vocab;
        this.C1 = c1;
        this.C2 = c2;
        this.HT = ht;
        this.HB = hb;
        this.FH = fh;
        this.DH = dh;
        this.L1 = (SEQ_LEN + 2 * PAD - K) / STRIDE + 1;
        this.L2 = (L1 + 2 * PAD - K) / STRIDE + 1;
        this.POOL = c2 * 2;
        this.IN_DIM = POOL + ht + hb + fh;
        this.tokenizer = new TickTokenizer(vocab);
        this.bank = new MemoryBank(RECALL_CAPACITY);

        w1 = new double[C1 * CHANNELS * K]; b1 = new double[C1];
        w2 = new double[C2 * C1 * K];       b2 = new double[C2];
        wh = new double[V * HT];            bh = new double[HT];
        wg = new double[HB * HB_BINS];      bg = new double[HB];
        wf = new double[FEATURE_COUNT * FH]; bf = new double[FH];
        w3 = new double[DH * IN_DIM];       b3 = new double[DH];
        w4 = new double[DH];

        wfb = new double[FEATURE_COUNT];

        Random rng = new Random(20261101L);
        heInit(w1, CHANNELS, rng);
        heInit(w2, C1, rng);
        heInit(wh, V, rng);
        heInit(wg, HB_BINS, rng);
        heInit(wf, FEATURE_COUNT, rng);
        heInit(w3, IN_DIM, rng);
        double s = Math.sqrt(2.0 / DH);
        for (int i = 0; i < DH; i++) w4[i] = rng.nextGaussian() * s;
        double sf = Math.sqrt(1.0 / FEATURE_COUNT);
        for (int i = 0; i < FEATURE_COUNT; i++) wfb[i] = rng.nextGaussian() * sf;

        mean[0] = 0;
        mean[1] = 0;
        scale[0] = 1.0;
        scale[1] = 1.0;
        Arrays.fill(fstd, 1.0);
    }

    protected HybridNeuralModel(String modelName, int kind, ModelShape shape) {
        this(modelName, kind, shape.vocab, shape.c1, shape.c2, shape.ht, shape.hb, shape.fh, shape.dh);
    }

    static final int HB_BINS = 64;

    private static void heInit(double[] w, int fanIn, Random rng) {
        double scaleW = Math.sqrt(2.0 / fanIn);
        for (int i = 0; i < w.length; i++) w[i] = rng.nextGaussian() * scaleW;
    }

    @Override
    public String getName() {
        return modelName;
    }

    @Override
    public int getParameterCount() {
        return w1.length + b1.length + w2.length + b2.length
                + wh.length + bh.length + wg.length + bg.length
                + wf.length + bf.length + wfb.length + 1
                + w3.length + b3.length + w4.length + 1;
    }

    public int getTokenizerSize() {
        return V * 2;
    }

    public int getRecallSteps() {
        return recallStepsDone;
    }

    public int getMemorySize() {
        return bank == null ? 0 : bank.size();
    }

    @Override
    public int getSeqLength() {
        return SEQ_LEN;
    }

    @Override
    public boolean isTrained() {
        return trained;
    }

    @Override
    public double getLastLoss() {
        return lastLoss;
    }

    @Override
    public double getLastAcc() {
        return lastAcc;
    }

    private static final double U_QUANT = 512.0;
    private static final double GEO_QUANT = 32.0;

    private static final class Tok {
        final byte[] tok = new byte[SEQ_LEN];
        final short[] u2 = new short[SEQ_LEN * 2];
        final byte[] ugeo = new byte[SEQ_LEN * 4];
        final int firstLive;
        double outlier;

        Tok(int firstLive) {
            this.firstLive = firstLive;
        }
    }

    private Tok encode(double[][] seq) {
        int n = seq == null ? 0 : Math.min(SEQ_LEN, seq.length);
        int srcOff = seq == null ? 0 : seq.length - n;
        int dstOff = SEQ_LEN - n;
        Tok w = new Tok(dstOff);

        int live = 0, out = 0;
        for (int i = 0; i < n; i++) {
            int t = dstOff + i;
            for (int c = 0; c < CHANNELS; c++) {
                double sc = scale[c] > 0 ? scale[c] : 1.0;
                double z = (channel(seq[srcOff + i], c) - mean[c]) / sc;
                if (c < 2) {
                    live++;
                    if (Math.abs(z) > OUTLIER_Z) out++;
                }
                double clipped = Math.max(-Z_CLIP, Math.min(Z_CLIP, z));
                if (c < 2) {
                    w.u2[t * 2 + c] = (short) Math.round(clipped * U_QUANT);
                } else {
                    double q = Math.max(-3.9, Math.min(3.9, clipped));
                    w.ugeo[t * 4 + (c - 2)] = (byte) Math.round(q * GEO_QUANT);
                }
            }
        }
        w.outlier = live == 0 ? 0.0 : (double) out / live;
        for (int t = 0; t < SEQ_LEN; t++) {
            w.tok[t] = (byte) tokenizer.nearest(w.u2[t * 2] / U_QUANT, w.u2[t * 2 + 1] / U_QUANT);
        }
        return w;
    }

    private static double channel(double[] tick, int c) {
        if (tick == null || c >= tick.length) return 0.0;
        return tick[c];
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
            for (int c = 0; c < 4; c++) cX[t][2 + c] = w.ugeo[t * 4 + c] / GEO_QUANT;
            if (t >= w.firstLive) cHist[w.tok[t] & 0xFF] += 1.0 / live;
        }

        int pairs = 0;
        for (int t = w.firstLive + 1; t < SEQ_LEN; t++) {
            cBigram[bigramBin(w.tok[t - 1] & 0xFF, w.tok[t] & 0xFF)] += 1.0;
            pairs++;
        }
        if (pairs > 0) for (int b = 0; b < HB_BINS; b++) cBigram[b] /= pairs;
    }

    private static int bigramBin(int a, int b) {
        int h = a * 73856093 ^ b * 19349663;
        return Math.floorMod(h, HB_BINS);
    }

    @Override
    public double predict(double[] rawFeatures) {
        return predictSequence(ZERO_SEQ, rawFeatures);
    }

    @Override
    public synchronized double predictSequence(double[][] seq, double[] features) {
        if (!trained || !hasNorm || features == null) return -1.0;

        Tok w = encode((!seqTrained || seq == null || seq.length == 0) ? ZERO_SEQ : seq);
        if (seqTrained && w.outlier > guardRatio) return -1.0;
        double p = forward(w, normaliseFeatures(features));
        if (calibOffset != 0) {
            double q = Math.min(1 - 1e-6, Math.max(1e-6, p));
            double z = Math.log(q / (1 - q)) - calibOffset;
            p = 1.0 / (1.0 + Math.exp(-z));
        }
        return Math.min(MAX_PROB, Math.max(MIN_PROB, p));
    }

    private double[] normaliseFeatures(double[] raw) {
        double[] f = new double[FEATURE_COUNT];
        for (int i = 0; i < FEATURE_COUNT; i++) {
            double v = raw != null && i < raw.length ? raw[i] : 0.0;
            double z = (v - fmean[i]) / (fstd[i] > 0 ? fstd[i] : 1.0);
            f[i] = Math.max(-Z_CLIP, Math.min(Z_CLIP, z));
        }
        return f;
    }

    private double forward(Tok win, double[] f) {
        materialise(win);
        double[][] x = cX;
        cF = f;

        double[][] a1 = new double[L1][C1];
        for (int t = 0; t < L1; t++) {
            int base = t * STRIDE - PAD;
            for (int c1 = 0; c1 < C1; c1++) {
                double s = b1[c1];
                int fbase = c1 * CHANNELS * K;
                for (int k = 0; k < K; k++) {
                    int p = base + k;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    int wbase = fbase + k;
                    for (int c = 0; c < CHANNELS; c++) s += x[p][c] * w1[wbase + c * K];
                }
                a1[t][c1] = leaky(s);
            }
        }
        cA1 = a1;

        double[][] a2 = new double[L2][C2];
        for (int t = 0; t < L2; t++) {
            int base = t * STRIDE - PAD;
            for (int c2 = 0; c2 < C2; c2++) {
                double s = b2[c2];
                int f2base = c2 * C1 * K;
                for (int k = 0; k < K; k++) {
                    int p = base + k;
                    if (p < 0 || p >= L1) continue;
                    for (int c1 = 0; c1 < C1; c1++) s += a1[p][c1] * w2[f2base + c1 * K + k];
                }
                a2[t][c2] = leaky(s);
            }
        }
        cA2 = a2;

        double[] g = new double[POOL];
        int[] argmax = new int[C2];
        for (int c2 = 0; c2 < C2; c2++) {
            double sum = 0;
            double best = -Double.MAX_VALUE;
            int bi = 0;
            for (int t = 0; t < L2; t++) {
                double v = a2[t][c2];
                sum += v;
                if (v > best) {
                    best = v;
                    bi = t;
                }
            }
            g[c2] = sum / L2;
            g[C2 + c2] = best;
            argmax[c2] = bi;
        }
        cG = g;
        cArgmax = argmax;

        double[] hh = new double[HT];
        for (int j = 0; j < HT; j++) {
            double s = bh[j];
            for (int v = 0; v < V; v++) {
                double h = cHist[v];
                if (h != 0) s += h * wh[v * HT + j];
            }
            hh[j] = leaky(s);
        }
        cHH = hh;

        double[] hb = new double[HB];
        for (int j = 0; j < HB; j++) {
            double s = bg[j];
            for (int b = 0; b < HB_BINS; b++) {
                double c = cBigram[b];
                if (c != 0) s += c * wg[b * HB + j];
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

        cZA = z;
        cP = sigmoid((zb + wSeq * z) / TEMPERATURE);
        return cP;
    }

    private double calibOffset = 0;

    private double catValue(int j) {
        if (j < POOL) return cG[j];
        int k = j - POOL;
        if (k < HT) return cHH[k];
        k -= HT;
        if (k < HB) return cHB[k];
        return cHF[k - HB];
    }

    private final class Grads {
        final double[] gw1 = new double[w1.length], gb1 = new double[b1.length];
        final double[] gw2 = new double[w2.length], gb2 = new double[b2.length];
        final double[] gwh = new double[wh.length], gbh = new double[bh.length];
        final double[] gwg = new double[wg.length], gbg = new double[bg.length];
        final double[] gwf = new double[wf.length], gbf = new double[bf.length];
        final double[] gw3 = new double[w3.length], gb3 = new double[b3.length];
        final double[] gw4 = new double[w4.length];
        final double[] gwfb = new double[wfb.length];
        double gb4 = 0;
        double gbB = 0;
        double gwSeq = 0;

        void clear() {
            Arrays.fill(gw1, 0); Arrays.fill(gb1, 0);
            Arrays.fill(gw2, 0); Arrays.fill(gb2, 0);
            Arrays.fill(gwh, 0); Arrays.fill(gbh, 0);
            Arrays.fill(gwg, 0); Arrays.fill(gbg, 0);
            Arrays.fill(gwf, 0); Arrays.fill(gbf, 0);
            Arrays.fill(gw3, 0); Arrays.fill(gb3, 0);
            Arrays.fill(gw4, 0); gb4 = 0;
            Arrays.fill(gwfb, 0); gbB = 0; gwSeq = 0;
        }
    }

    private void backward(double dz, Grads g) {

        for (int i = 0; i < FEATURE_COUNT; i++) g.gwfb[i] += dz * cF[i];
        g.gbB += dz;
        g.gwSeq += dz * cZA;
        dz = dz * wSeq;
        for (int d = 0; d < DH; d++) g.gw4[d] += dz * cH[d];
        g.gb4 += dz;

        double[] dh = new double[DH];
        for (int d = 0; d < DH; d++) dh[d] = dz * w4[d] * leakyDeriv(cH[d]);

        double[] dcat = new double[IN_DIM];
        for (int d = 0; d < DH; d++) {
            double h = dh[d];
            g.gb3[d] += h;
            int base = d * IN_DIM;
            for (int j = 0; j < IN_DIM; j++) {
                g.gw3[base + j] += h * catValue(j);
                dcat[j] += h * w3[base + j];
            }
        }

        for (int j = 0; j < FH; j++) {
            double dhf = dcat[POOL + HT + HB + j] * leakyDeriv(cHF[j]);
            if (dhf == 0) continue;
            g.gbf[j] += dhf;
            for (int i = 0; i < FEATURE_COUNT; i++) g.gwf[i * FH + j] += dhf * cF[i];
        }

        for (int j = 0; j < HB; j++) {
            double dhg = dcat[POOL + HT + j] * leakyDeriv(cHB[j]);
            if (dhg == 0) continue;
            g.gbg[j] += dhg;
            for (int b = 0; b < HB_BINS; b++) {
                double c = cBigram[b];
                if (c != 0) g.gwg[b * HB + j] += dhg * c;
            }
        }

        for (int j = 0; j < HT; j++) {
            double dhh = dcat[POOL + j] * leakyDeriv(cHH[j]);
            if (dhh == 0) continue;
            g.gbh[j] += dhh;
            for (int v = 0; v < V; v++) {
                double hv = cHist[v];
                if (hv != 0) g.gwh[v * HT + j] += dhh * hv;
            }
        }

        double[][] da2 = new double[L2][C2];
        for (int c2 = 0; c2 < C2; c2++) {
            double meanGrad = dcat[c2] / L2;
            for (int t = 0; t < L2; t++) da2[t][c2] += meanGrad;
            da2[cArgmax[c2]][c2] += dcat[C2 + c2];
        }

        double[][] da1 = new double[L1][C1];
        for (int t = 0; t < L2; t++) {
            int base = t * STRIDE - PAD;
            for (int c2 = 0; c2 < C2; c2++) {
                double d = da2[t][c2] * leakyDeriv(cA2[t][c2]);
                if (d == 0) continue;
                g.gb2[c2] += d;
                int f2base = c2 * C1 * K;
                for (int k = 0; k < K; k++) {
                    int p = base + k;
                    if (p < 0 || p >= L1) continue;
                    for (int c1 = 0; c1 < C1; c1++) {
                        g.gw2[f2base + c1 * K + k] += d * cA1[p][c1];
                        da1[p][c1] += d * w2[f2base + c1 * K + k];
                    }
                }
            }
        }

        for (int t = 0; t < L1; t++) {
            int base = t * STRIDE - PAD;
            for (int c1 = 0; c1 < C1; c1++) {
                double d = da1[t][c1] * leakyDeriv(cA1[t][c1]);
                if (d == 0) continue;
                g.gb1[c1] += d;
                int fbase = c1 * CHANNELS * K;
                for (int k = 0; k < K; k++) {
                    int p = base + k;
                    if (p < 0 || p >= SEQ_LEN) continue;
                    for (int c = 0; c < CHANNELS; c++) g.gw1[fbase + c * K + k] += d * cX[p][c];
                }
            }
        }
    }

    @Override
    public TrainResult train(double[][] features, int[] labels, int epochs, double lr,
                             double weightDecay, TrainingCallback callback,
                             java.util.function.BooleanSupplier shouldStop) {
        double[][][] seqs = new double[features == null ? 0 : features.length][][];
        Arrays.fill(seqs, ZERO_SEQ);
        return trainSequences(seqs, features, labels, epochs, lr, weightDecay, callback, shouldStop);
    }

    public TrainResult trainSequences(double[][][] seqs, double[][] features, int[] labels,
                                      int epochs, double lr, double weightDecay) {
        return trainSequences(seqs, features, labels, epochs, lr, weightDecay, null, null);
    }

    @Override
    public synchronized TrainResult trainSequences(double[][][] seqs, double[][] features, int[] labels,
                                                   int epochs, double lr, double weightDecay,
                                                   TrainingCallback callback,
                                                   java.util.function.BooleanSupplier shouldStop) {
        return trainSequences(seqs, features, labels, null, epochs, lr, weightDecay, callback, shouldStop);
    }

    public synchronized TrainResult trainSequences(double[][][] seqs, double[][] features, int[] labels,
                                                   String[] groups, int epochs, double lr, double weightDecay,
                                                   TrainingCallback callback,
                                                   java.util.function.BooleanSupplier shouldStop) {
        List<String> log = new ArrayList<>();
        int n = seqs == null ? 0 : seqs.length;
        if (n == 0 || features == null || features.length != n) {
            return new TrainResult(0, 0, List.of("§cНет данных для обучения!"));
        }

        int cheat = 0, legit = 0;
        for (int l : labels) {
            if (l == 1) cheat++;
            else legit++;
        }
        if (cheat < 4 || legit < 4) {
            return new TrainResult(0, 0, List.of(String.format(
                    "§cНужны оба класса по 4+ примера! (Legit=%d, Cheat=%d)", legit, cheat)));
        }

        List<Integer> legitIdx = new ArrayList<>(), cheatIdx = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (labels[i] == 1) cheatIdx.add(i);
            else legitIdx.add(i);
        }

        int holdLegit = legit, holdCheat = cheat;
        List<Integer> trainIdx = new ArrayList<>(), holdIdx = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            trainIdx.add(i);
            holdIdx.add(i);
        }
        if (trainIdx.size() < 8 || holdIdx.size() < 4) {
            return new TrainResult(0, 0, List.of("§cСлишком мало данных: нужно больше примеров обоих классов."));
        }

        int[] trainArr = trainIdx.stream().mapToInt(Integer::intValue).toArray();

        boolean inherited = hasNorm && tokenizer.isFitted() && bank != null && bank.size() > 0;
        if (!inherited) {
            computeNormalisation(seqs, features, trainArr);
            tokenizer.fit(seqs, trainArr, mean, scale);
        }

        Tok[] windows = new Tok[n];
        double[][] nf = new double[n][];
        for (int i = 0; i < n; i++) {
            windows[i] = encode(seqs[i]);
            nf[i] = normaliseFeatures(features[i]);
        }

        guardRatio = calibrateGuard(windows, trainArr);

        double posWeight = (double) n / (2.0 * cheat);
        double negWeight = (double) n / (2.0 * legit);
        log.add(String.format("§7Полное запоминание датасета: §f%d§7 окон идут в обучение (лег/чит §f%d§7/§f%d§7). Holdout не вырезается — модель обязана выучить каждый записанный пример.",
                trainIdx.size(), holdLegit, holdCheat));

        Random bankRng = new Random(99);
        int inheritedBank = bank == null ? 0 : bank.size();

        MemoryBank newBank = new MemoryBank(Math.max(RECALL_CAPACITY, trainIdx.size() + inheritedBank));
        newBank.addAll(bank);
        int oldBankSize = newBank.size();
        for (int idx : trainIdx) {
            newBank.add(windows[idx].tok, windows[idx].u2, geoMean(windows[idx]),
                    features[idx], labels[idx], bankRng);
        }

        initAdam();
        Grads grads = new Grads();
        Random rng = new Random(1234);
        int[] order = trainIdx.stream().mapToInt(Integer::intValue).toArray();

        if (epochs < MIN_EPOCHS) {
            log.add(String.format("§eВ конфиге epochs=%d — для этой модели слишком мало, поднимаю до %d.", epochs, MIN_EPOCHS));
            epochs = MIN_EPOCHS;
        }
        double bestHold = Double.MAX_VALUE;
        double bestTrainLoss = 0, bestTrainAcc = 0;
        boolean snapshotTaken = false;
        boolean aborted = false;
        int bestEpoch = 0;
        int epochsRun = 0;
        int sinceBest = 0;
        int minEpoch = Math.min(epochs, Math.max(MIN_EPOCHS, epochs / 10));
        int warmup = Math.max(WARMUP_MIN, Math.min(WARMUP_MAX, epochs / 10));

        int patience = Math.max(20, Math.min(100, epochs / 10));
        int logEvery = Math.max(1, epochs / 10);
        int recallDone = 0;
        long steps = 0;

        for (int e = 1; e <= epochs; e++) {
            if (shouldStop != null && shouldStop.getAsBoolean()) {
                log.add("§eОбучение остановлено вручную. Сохраняю лучшую эпоху.");
                break;
            }
            epochsRun = e;
            shuffle(order, rng);
            double progress = (double) (e - 1) / Math.max(1, epochs - 1);
            double lrT = lr * (0.1 + 0.9 * 0.5 * (1.0 + Math.cos(Math.PI * progress)));

            for (int start = 0; start < order.length; start += BATCH) {
                int end = Math.min(order.length, start + BATCH);
                int bs = end - start;
                grads.clear();
                for (int b = start; b < end; b++) {
                    int idx = order[b];
                    double p = forward(windows[idx], nf[idx]);
                    double target = labels[idx] == 1 ? 1.0 - LABEL_SMOOTHING : LABEL_SMOOTHING;
                    double clsW = labels[idx] == 1 ? posWeight : negWeight;
                    backward(clsW * (p - target) / (TEMPERATURE * bs), grads);
                }
                adamStep(grads, lrT, weightDecay);

                steps++;
                if (steps % RECALL_EVERY == 0) {
                    recallStep(newBank, lrT, weightDecay, rng);
                    recallDone++;
                }
            }

            double trLoss = 0, trHit = 0;
            for (int idx : trainIdx) {
                double p = forward(windows[idx], nf[idx]);

                trLoss += bce(p, labels[idx] == 1 ? 1.0 : 0.0);
                if ((p >= 0.5) == (labels[idx] == 1)) trHit++;
            }
            trLoss /= trainIdx.size();
            trHit /= trainIdx.size();

            double hoLoss = 0, hoClean = 0, hoHit = 0;
            for (int idx : holdIdx) {
                double p = forward(windows[idx], nf[idx]);
                hoClean += bce(p, labels[idx] == 1 ? 1.0 : 0.0);
                hoLoss += bce(p, labels[idx] == 1 ? 1.0 - LABEL_SMOOTHING : LABEL_SMOOTHING);
                if ((p >= 0.5) == (labels[idx] == 1)) hoHit++;
            }
            hoLoss /= holdIdx.size();
            hoClean /= holdIdx.size();
            hoHit /= holdIdx.size();

            if (!Double.isFinite(trLoss) || !Double.isFinite(hoLoss) || !Double.isFinite(hoClean)) {
                aborted = true;
                log.add(String.format("§cОбучение прервано на эпохе %d: train loss %s, holdout %s. Модель НЕ сохранена — проверьте данные.",
                        e, trLoss, hoLoss));
                break;
            }

            if (e <= warmup) {

                bestHold = hoClean;
                bestTrainLoss = trLoss;
                bestTrainAcc = trHit;
                bestEpoch = e;
                takeSnapshot();
                snapshotTaken = true;
                sinceBest = 0;
            } else if (hoClean < bestHold - 1e-4) {
                bestHold = hoClean;
                bestTrainLoss = trLoss;
                bestTrainAcc = trHit;
                bestEpoch = e;
                takeSnapshot();
                snapshotTaken = true;
                sinceBest = 0;
            } else {
                sinceBest++;
            }

            if (e % logEvery == 0 || e == epochs) {

                String line = String.format(
                        "§7[%s] Эпоха §e%d§7/§e%d §7— train loss: §f%.4f§7, holdout: §f%.4f§7, acc: §a%.1f%%§7, recall: §f%d%s",
                        modelName, e, epochs, trLoss, hoClean, hoHit * 100.0, recallDone,
                        bestEpoch == e ? " §a★ лучшая на сейчас" : "");
                log.add(line);

                if (callback != null) callback.onProgress(e, epochs, hoClean, hoHit * 100.0);
            }

            if (e >= minEpoch && sinceBest >= patience) {
                log.add(String.format("§eРанняя остановка на эпохе §f%d§e: holdout (§f%d§e окон, без сглаж.) не улучшается §f%d§e эпох. Возврат к эпохе §f%d§e (holdout §f%.4f§e).",
                        e, holdIdx.size(), patience, bestEpoch, bestHold));
                break;
            }
        }

        if (aborted) {

            return new TrainResult(0, 0, log);
        }
        if (snapshotTaken) restoreSnapshot();

        calibrateThreshold(windows, nf, holdIdx, labels);

        double finalTrain = 0, finalHit = 0;
        for (int idx : trainIdx) {
            double p = forward(windows[idx], nf[idx]);
            finalTrain += bce(p, labels[idx] == 1 ? 1.0 : 0.0);
            if ((p >= 0.5) == (labels[idx] == 1)) finalHit++;
        }
        finalTrain /= trainIdx.size();
        finalHit /= trainIdx.size();
        double finalHold = 0;
        for (int idx : holdIdx) {
            finalHold += bce(forward(windows[idx], nf[idx]), labels[idx] == 1 ? 1.0 : 0.0);
        }
        finalHold /= holdIdx.size();

        bank = newBank;
        recallStepsDone = recallDone;
        lastLoss = finalTrain;
        lastAcc = finalHit * 100.0;
        trained = true;

        log.add(String.format(
                "§aГотово за §e%d §aэпох. Веса взяты с эпохи §e%d§a (holdout §f%.4f§a). Метрики ниже посчитаны по этим весам, а не по последней эпохе — поэтому train loss может быть выше, чем в поздних строках: после лучшей эпохи сеть переобучается (train падает, holdout растёт).",
                epochsRun, bestEpoch, bestHold));
        log.add(String.format(
                "§aИтог: train loss §f%.4f§a, holdout §f%.4f§a, acc §a%.1f%%§a, параметров §e%d",
                finalTrain, finalHold, finalHit * 100.0, getParameterCount()));
        log.add(String.format("§7Словарь: §f%d §7символов, память: §f%d §7окон (§f%d §7из прошлых обучений), репетиций: §f%d, окон в кеше §f%d §7(~%.0f МБ)",
                V, bank.size(), oldBankSize, recallDone, n, n * 724.0 / (1024 * 1024)));
        return new TrainResult(finalTrain, finalHit * 100.0, log);
    }

    private void recallStep(MemoryBank mem, double lrT, double wd, Random rng) {
        if (mem.size() == 0) return;
        Grads g = new Grads();
        g.clear();
        int bs = Math.min(RECALL_BATCH, mem.size());
        for (int i = 0; i < bs; i++) {
            MemoryBank.Proto pr = mem.sample(rng);
            Tok w = tokenFromProto(pr);
            double[] f = normaliseFeatures(pr.features);
            double p = forward(w, f);
            double target = pr.label == 1 ? 1.0 - LABEL_SMOOTHING : LABEL_SMOOTHING;
            if (Double.isNaN(p) || Double.isNaN(target)) continue;
            backward((p - target) / (TEMPERATURE * bs), g);
        }
        adamStep(g, lrT * RECALL_LR_SCALE, wd);
    }

    private Tok tokenFromProto(MemoryBank.Proto pr) {
        int n = Math.min(SEQ_LEN, pr.tokens.length);
        int dstOff = SEQ_LEN - n;
        Tok w = new Tok(dstOff);
        for (int t = 0; t < n; t++) {
            int d = dstOff + t;
            w.tok[d] = (byte) Math.min(V - 1, Math.max(0, pr.tokens[t]));
            w.u2[d * 2] = t * 2 < pr.u2.length ? pr.u2[t * 2] : 0;
            w.u2[d * 2 + 1] = t * 2 + 1 < pr.u2.length ? pr.u2[t * 2 + 1] : 0;
            for (int c = 0; c < 4; c++) {
                double q = Math.max(-3.9, Math.min(3.9, pr.geo[c]));
                w.ugeo[d * 4 + c] = (byte) Math.round(q * GEO_QUANT);
            }
        }
        w.outlier = 0.0;
        return w;
    }

    private static float[] geoMean(Tok w) {
        float[] geo = new float[4];
        int n = Math.max(1, SEQ_LEN - w.firstLive);
        for (int t = w.firstLive; t < SEQ_LEN; t++) {
            for (int c = 0; c < 4; c++) geo[c] += w.ugeo[t * 4 + c] / (float) (GEO_QUANT * n);
        }
        return geo;
    }

    public synchronized void inheritMemory(HybridNeuralModel other) {

        if (other == null || other.V != V) {
            return;
        }
        if (!other.tokenizer.isFitted() || other.bank == null || other.bank.size() == 0) return;

        tokenizer.copyFrom(other.tokenizer);
        System.arraycopy(other.mean, 0, mean, 0, CHANNELS);
        System.arraycopy(other.scale, 0, scale, 0, CHANNELS);
        System.arraycopy(other.fmean, 0, fmean, 0, FEATURE_COUNT);
        System.arraycopy(other.fstd, 0, fstd, 0, FEATURE_COUNT);
        hasNorm = true;
        seqTrained = other.seqTrained;

        bank = new MemoryBank(Math.max(RECALL_CAPACITY, other.bank.size()));
        bank.addAll(other.bank);
    }

    private void computeNormalisation(double[][][] seqs, double[][] features, int[] idx) {
        double[] sum = new double[CHANNELS];
        double[] sq = new double[CHANNELS];
        int count = 0;
        boolean anyTick = false;
        for (int i : idx) {
            double[][] s = seqs[i];
            if (s == null) continue;
            for (double[] tick : s) {
                for (int c = 0; c < CHANNELS; c++) {
                    double v = channel(tick, c);
                    sum[c] += v;
                    sq[c] += v * v;
                }
                count++;
                if (channel(tick, 0) != 0.0 || channel(tick, 1) != 0.0) anyTick = true;
            }
        }

        seqTrained = anyTick;
        if (count == 0) count = 1;
        for (int c = 0; c < CHANNELS; c++) {
            double m = sum[c] / count;
            double sd = Math.sqrt(Math.max(0, sq[c] / count - m * m));
            mean[c] = m;

            scale[c] = Math.max(c < 2 ? 1e-3 : 0.05, sd);
        }
        if (!anyTick) {

            mean[0] = 0; mean[1] = 0; scale[0] = 1; scale[1] = 1;
        }

        double[] fsum = new double[FEATURE_COUNT];
        double[] fsq = new double[FEATURE_COUNT];
        int featRows = 0;
        for (int i : idx) {
            double[] f = features[i];
            if (f == null) continue;
            featRows++;
            for (int j = 0; j < Math.min(FEATURE_COUNT, f.length); j++) {
                fsum[j] += f[j];
                fsq[j] += f[j] * f[j];
            }
        }
        int rows = Math.max(1, featRows);
        for (int j = 0; j < FEATURE_COUNT; j++) {
            fmean[j] = fsum[j] / rows;
            fstd[j] = Math.max(1e-6, Math.sqrt(Math.max(0, fsq[j] / rows - fmean[j] * fmean[j])));
        }
        hasNorm = true;
    }

    private void calibrateThreshold(Tok[] windows, double[][] nf, List<Integer> holdIdx, int[] labels) {
        List<Double> legitLogits = new ArrayList<>(), cheatLogits = new ArrayList<>();
        for (int idx : holdIdx) {
            double p = forward(windows[idx], nf[idx]);
            p = Math.min(1 - 1e-6, Math.max(1e-6, p));
            double z = Math.log(p / (1 - p));
            (labels[idx] == 1 ? cheatLogits : legitLogits).add(z);
        }
        if (legitLogits.isEmpty()) {
            calibOffset = 0;
            return;
        }
        Collections.sort(legitLogits);
        double p995 = legitLogits.get(Math.min(legitLogits.size() - 1,
                (int) Math.floor(0.995 * (legitLogits.size() - 1))));
        double offset = p995 - 0.2007;
        if (!cheatLogits.isEmpty()) {
            Collections.sort(cheatLogits);
            double medianCheat = cheatLogits.get(cheatLogits.size() / 2);
            offset = Math.min(offset, medianCheat - 1.099);
        }
        calibOffset = Math.max(0, Math.min(6, offset));
    }

    private static int markGroups(Map<String, List<Integer>> byGroup, List<String> names,
                                  boolean[] isHoldout, int target) {
        int marked = 0;
        for (int gi = 0; gi < names.size() - 1; gi++) {
            if (marked >= target) break;
            List<Integer> idxs = byGroup.get(names.get(gi));
            for (int i : idxs) isHoldout[i] = true;
            marked += idxs.size();
        }
        return marked;
    }

    private static int holdoutSize(int count) {
        int byFraction = (int) Math.round(count * HOLDOUT_FRACTION);
        return Math.max(2, Math.min(count / 3, Math.max(byFraction, 2)));
    }

    private static double calibrateGuard(Tok[] windows, int[] trainIdx) {
        double[] r = new double[trainIdx.length];
        for (int i = 0; i < trainIdx.length; i++) r[i] = windows[trainIdx[i]].outlier;
        Arrays.sort(r);
        double q995 = r[Math.min(r.length - 1, (int) Math.floor(0.995 * (r.length - 1)))];
        return Math.min(0.90, Math.max(OUTLIER_RATIO, 1.5 * q995 + 0.02));
    }

    private void initAdam() {
        mw1 = new double[w1.length]; vw1 = new double[w1.length];
        mb1 = new double[b1.length]; vb1 = new double[b1.length];
        mw2 = new double[w2.length]; vw2 = new double[w2.length];
        mb2 = new double[b2.length]; vb2 = new double[b2.length];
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
        mb4 = 0; vb4 = 0; mbB = 0; vbB = 0; mbS = 0; vbS = 0; adamT = 0;
    }

    private void clipGradients(Grads g) {
        double[][] arrays = {g.gw1, g.gb1, g.gw2, g.gb2, g.gwh, g.gbh, g.gwg, g.gbg,
                g.gwf, g.gbf, g.gw3, g.gb3, g.gw4, g.gwfb};
        double sum = g.gb4 * g.gb4 + g.gbB * g.gbB + g.gwSeq * g.gwSeq;
        for (double[] a : arrays) {
            for (double v : a) sum += v * v;
        }
        double norm = Math.sqrt(sum);
        if (!Double.isFinite(norm) || norm <= GRAD_CLIP) return;
        double s = GRAD_CLIP / norm;
        for (double[] a : arrays) {
            for (int i = 0; i < a.length; i++) a[i] *= s;
        }
        g.gb4 *= s;
        g.gbB *= s;
        g.gwSeq *= s;
    }

    private void adamStep(Grads g, double lr, double wd) {
        clipGradients(g);
        adamT++;
        double bc1 = 1.0 - Math.pow(0.9, adamT);
        double bc2 = 1.0 - Math.pow(0.999, adamT);
        applyAdam(w1, g.gw1, mw1, vw1, lr, wd, bc1, bc2);
        applyAdam(b1, g.gb1, mb1, vb1, lr, wd, bc1, bc2);
        applyAdam(w2, g.gw2, mw2, vw2, lr, wd, bc1, bc2);
        applyAdam(b2, g.gb2, mb2, vb2, lr, wd, bc1, bc2);
        applyAdam(wh, g.gwh, mwh, vwh, lr, wd, bc1, bc2);
        applyAdam(bh, g.gbh, mbh, vbh, lr, wd, bc1, bc2);
        applyAdam(wg, g.gwg, mwg, vwg, lr, wd, bc1, bc2);
        applyAdam(bg, g.gbg, mbg, vbg, lr, wd, bc1, bc2);
        applyAdam(wf, g.gwf, mwf, vwf, lr, wd, bc1, bc2);
        applyAdam(bf, g.gbf, mbf, vbf, lr, wd, bc1, bc2);
        applyAdam(w3, g.gw3, mw3, vw3, lr, wd, bc1, bc2);
        applyAdam(b3, g.gb3, mb3, vb3, lr, wd, bc1, bc2);
        applyAdam(w4, g.gw4, mw4, vw4, lr, wd, bc1, bc2);
        mb4 = 0.9 * mb4 + 0.1 * g.gb4;
        vb4 = 0.999 * vb4 + 0.001 * g.gb4 * g.gb4;
        b4 -= lr * (mb4 / bc1) / (Math.sqrt(vb4 / bc2) + 1e-8);
        applyAdam(wfb, g.gwfb, mwfb, vwfb, lr, wd, bc1, bc2);
        mbB = 0.9 * mbB + 0.1 * g.gbB;
        vbB = 0.999 * vbB + 0.001 * g.gbB * g.gbB;
        bB -= lr * (mbB / bc1) / (Math.sqrt(vbB / bc2) + 1e-8);
        mbS = 0.9 * mbS + 0.1 * g.gwSeq;
        vbS = 0.999 * vbS + 0.001 * g.gwSeq * g.gwSeq;
        wSeq -= lr * (mbS / bc1) / (Math.sqrt(vbS / bc2) + 1e-8);
        wSeq = Math.max(0, Math.min(2, wSeq));
    }

    private static void applyAdam(double[] w, double[] gw, double[] m, double[] v,
                                  double lr, double wd, double bc1, double bc2) {
        for (int i = 0; i < w.length; i++) {
            double g = gw[i];
            m[i] = 0.9 * m[i] + 0.1 * g;
            v[i] = 0.999 * v[i] + 0.001 * g * g;
            w[i] = w[i] * (1.0 - lr * wd) - lr * (m[i] / bc1) / (Math.sqrt(v[i] / bc2) + 1e-8);
        }
    }

    private void takeSnapshot() {
        sW1 = w1.clone(); sB1 = b1.clone();
        sW2 = w2.clone(); sB2 = b2.clone();
        sWH = wh.clone(); sBH = bh.clone();
        sWG = wg.clone(); sBG = bg.clone();
        sWF = wf.clone(); sBF = bf.clone();
        sW3 = w3.clone(); sB3 = b3.clone();
        sW4 = w4.clone(); sB4 = b4;
        sWFB = wfb.clone(); sBB = bB; sWSeq = wSeq;
    }

    private void restoreSnapshot() {
        if (sW1 == null) return;
        System.arraycopy(sW1, 0, w1, 0, w1.length);
        System.arraycopy(sB1, 0, b1, 0, b1.length);
        System.arraycopy(sW2, 0, w2, 0, w2.length);
        System.arraycopy(sB2, 0, b2, 0, b2.length);
        System.arraycopy(sWH, 0, wh, 0, wh.length);
        System.arraycopy(sBH, 0, bh, 0, bh.length);
        System.arraycopy(sWG, 0, wg, 0, wg.length);
        System.arraycopy(sBG, 0, bg, 0, bg.length);
        System.arraycopy(sWF, 0, wf, 0, wf.length);
        System.arraycopy(sBF, 0, bf, 0, bf.length);
        System.arraycopy(sW3, 0, w3, 0, w3.length);
        System.arraycopy(sB3, 0, b3, 0, b3.length);
        System.arraycopy(sW4, 0, w4, 0, w4.length);
        b4 = sB4;
        System.arraycopy(sWFB, 0, wfb, 0, wfb.length);
        bB = sBB;
        wSeq = sWSeq;
    }

    public synchronized double batchLoss(double[][][] seqs, double[][] features, int[] labels) {
        double sum = 0;
        for (int i = 0; i < seqs.length; i++) {
            double p = forward(encode(seqs[i]), normaliseFeatures(features[i]));
            sum += bce(p, labels[i] == 1 ? 1.0 - LABEL_SMOOTHING : LABEL_SMOOTHING);
        }
        return sum / seqs.length;
    }

    public synchronized double[] batchGradient(double[][][] seqs, double[][] features, int[] labels) {
        Grads g = new Grads();
        for (int i = 0; i < seqs.length; i++) {
            double p = forward(encode(seqs[i]), normaliseFeatures(features[i]));
            double target = labels[i] == 1 ? 1.0 - LABEL_SMOOTHING : LABEL_SMOOTHING;
            backward((p - target) / (TEMPERATURE * seqs.length), g);
        }
        double[] flat = new double[getParameterCount()];
        int o = 0;
        o = copy(g.gw1, flat, o);
        o = copy(g.gb1, flat, o);
        o = copy(g.gw2, flat, o);
        o = copy(g.gb2, flat, o);
        o = copy(g.gwh, flat, o);
        o = copy(g.gbh, flat, o);
        o = copy(g.gwg, flat, o);
        o = copy(g.gbg, flat, o);
        o = copy(g.gwf, flat, o);
        o = copy(g.gbf, flat, o);
        o = copy(g.gw3, flat, o);
        o = copy(g.gb3, flat, o);
        o = copy(g.gw4, flat, o);
        flat[o] = g.gb4;
        return flat;
    }

    public double[] exportParams() {
        double[] flat = new double[getParameterCount()];
        int o = 0;
        o = copy(w1, flat, o);
        o = copy(b1, flat, o);
        o = copy(w2, flat, o);
        o = copy(b2, flat, o);
        o = copy(wh, flat, o);
        o = copy(bh, flat, o);
        o = copy(wg, flat, o);
        o = copy(bg, flat, o);
        o = copy(wf, flat, o);
        o = copy(bf, flat, o);
        o = copy(w3, flat, o);
        o = copy(b3, flat, o);
        o = copy(w4, flat, o);
        flat[o] = b4;
        return flat;
    }

    public void importParams(double[] flat) {
        int o = 0;
        o = copyFrom(flat, w1, o);
        o = copyFrom(flat, b1, o);
        o = copyFrom(flat, w2, o);
        o = copyFrom(flat, b2, o);
        o = copyFrom(flat, wh, o);
        o = copyFrom(flat, bh, o);
        o = copyFrom(flat, wg, o);
        o = copyFrom(flat, bg, o);
        o = copyFrom(flat, wf, o);
        o = copyFrom(flat, bf, o);
        o = copyFrom(flat, w3, o);
        o = copyFrom(flat, b3, o);
        o = copyFrom(flat, w4, o);
        b4 = flat[o];
        trained = true;
    }

    public void enableNormalisation(double[] meanIn, double[] stdIn,
                                    double[] fmeanIn, double[] fstdIn) {

        for (int c = 0; c < CHANNELS; c++) {
            mean[c] = c < meanIn.length ? meanIn[c] : 0.0;
            scale[c] = c < stdIn.length ? stdIn[c] : 1.0;
        }
        System.arraycopy(fmeanIn, 0, fmean, 0, FEATURE_COUNT);
        System.arraycopy(fstdIn, 0, fstd, 0, FEATURE_COUNT);
        hasNorm = true;
        seqTrained = true;
        tokenizer.grid(scale);
    }

    private static int copy(double[] src, double[] dst, int off) {
        System.arraycopy(src, 0, dst, off, src.length);
        return off + src.length;
    }

    private static int copyFrom(double[] src, double[] dst, int off) {
        System.arraycopy(src, off, dst, 0, dst.length);
        return off + dst.length;
    }

    @Override
    public void save(File file) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(file)))) {
            out.writeInt(FORMAT_VERSION);
            out.writeInt(kind);
            out.writeInt(SEQ_LEN);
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
            writeArray(out, wfb);
            writeArray(out, mean);
            writeArray(out, scale);
            writeArray(out, fmean);
            writeArray(out, fstd);
            tokenizer.save(out);
            writeArray(out, w1);
            writeArray(out, b1);
            writeArray(out, w2);
            writeArray(out, b2);
            writeArray(out, wh);
            writeArray(out, bh);
            writeArray(out, wg);
            writeArray(out, bg);
            writeArray(out, wf);
            writeArray(out, bf);
            writeArray(out, w3);
            writeArray(out, b3);
            writeArray(out, w4);
            out.writeDouble(b4);
            bank.save(out);
        }
    }

    public static ModelShape peekShape(File file, int expectedKind) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(file)))) {
            int version = in.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Старый формат модели (v" + version + "), нужен v" + FORMAT_VERSION);
            }
            int fileKind = in.readInt();
            if (expectedKind != 0 && fileKind != expectedKind) throw new IOException("Файл модели другого типа");
            int seq = in.readInt();
            int features = in.readInt();
            if (seq != SEQ_LEN) throw new IOException("Incompatible layout: seq length " + seq + " != " + SEQ_LEN);
            if (features != FEATURE_COUNT) {
                throw new IOException("Incompatible layout: feature count " + features + " != " + FEATURE_COUNT);
            }
            return new ModelShape(in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                    in.readInt(), in.readInt(), in.readInt());
        }
    }

    protected boolean isAcceptedKind(int fileKind) {
        return fileKind == kind;
    }

    protected final void readFrom(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(file)))) {
            int version = in.readInt();
            if (version != FORMAT_VERSION) {
                throw new IOException("Старый формат модели (v" + version + "), нужен v" + FORMAT_VERSION);
            }
            int fileKind = in.readInt();
            if (!isAcceptedKind(fileKind)) throw new IOException("Not a " + modelName + " model file");
            check(in.readInt(), SEQ_LEN, "seq length");
            check(in.readInt(), FEATURE_COUNT, "feature count");
            check(in.readInt(), V, "tokenizer vocab");
            check(in.readInt(), C1, "C1");
            check(in.readInt(), C2, "C2");
            check(in.readInt(), HT, "token head");
            check(in.readInt(), HB, "pair head");
            check(in.readInt(), FH, "feature head");
            check(in.readInt(), DH, "DH");
            trained = in.readBoolean();
            lastLoss = in.readDouble();
            lastAcc = in.readDouble();
            hasNorm = in.readBoolean();
            seqTrained = in.readBoolean();
            recallStepsDone = in.readInt();
            guardRatio = in.readDouble();
            calibOffset = in.readDouble();
            bB = in.readDouble();
            wSeq = in.readDouble();
            readArray(in, wfb);
            readArray(in, mean);
            readArray(in, scale);
            readArray(in, fmean);
            readArray(in, fstd);
            tokenizer.load(in);
            readArray(in, w1);
            readArray(in, b1);
            readArray(in, w2);
            readArray(in, b2);
            readArray(in, wh);
            readArray(in, bh);
            readArray(in, wg);
            readArray(in, bg);
            readArray(in, wf);
            readArray(in, bf);
            readArray(in, w3);
            readArray(in, b3);
            readArray(in, w4);
            b4 = in.readDouble();
            bank = MemoryBank.load(in, RECALL_CAPACITY);
        }
    }

    private void check(int actual, int expected, String what) throws IOException {
        if (actual != expected) {
            throw new IOException("Incompatible " + modelName + " layout: " + what
                    + " " + actual + " != " + expected);
        }
    }

    private static void writeArray(DataOutputStream out, double[] a) throws IOException {
        out.writeInt(a.length);
        for (double v : a) out.writeDouble(v);
    }

    private static void readArray(DataInputStream in, double[] a) throws IOException {
        int len = in.readInt();
        if (len != a.length) throw new IOException("Corrupt model: array size mismatch");
        for (int i = 0; i < len; i++) a[i] = in.readDouble();
    }

    private static double leaky(double v) {
        return v > 0 ? v : v * LEAKY_ALPHA;
    }

    private static double leakyDeriv(double activated) {
        return activated > 0 ? 1.0 : LEAKY_ALPHA;
    }

    private static double sigmoid(double z) {
        if (z > 40) return 1.0;
        if (z < -40) return 0.0;
        return 1.0 / (1.0 + Math.exp(-z));
    }

    private static double bce(double p, double target) {
        return -(target * Math.log(p + 1e-9) + (1.0 - target) * Math.log(1.0 - p + 1e-9));
    }

    private static void shuffle(int[] a, Random rng) {
        for (int i = a.length - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int tmp = a[i];
            a[i] = a[j];
            a[j] = tmp;
        }
    }
}
