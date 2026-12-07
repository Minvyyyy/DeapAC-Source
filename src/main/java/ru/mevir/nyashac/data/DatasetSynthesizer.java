package ru.mevir.nyashac.data;

import ru.mevir.nyashac.feature.FeatureExtractor;
import ru.mevir.nyashac.ml.HybridNeuralModel;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class DatasetSynthesizer {

    public record Stats(int filesIn, int filesOut, int windowsIn, int windowsOut,
                        int skippedNonAim, int fromSynthetic) {}

    private static final int SEQ_MAGIC = 0x53455133;
    private static final int SEQ_MAGIC_V2 = 0x53455132;
    private static final String SYNTH_TAG = "_syn";

    private DatasetSynthesizer() {}

    public static Stats generate(Path seqDir, double multiplier, boolean includeSynth) throws IOException {
        return generate(seqDir, multiplier, includeSynth, null);
    }

    public static Stats generate(Path seqDir, double multiplier, boolean includeSynth, String nameFilter) throws IOException {
        File[] files = seqDir.toFile().listFiles((dir, name) -> {
            if (!name.endsWith(".bin")) return false;
            if (nameFilter != null && !nameFilter.isBlank()) {
                return name.toLowerCase().contains(nameFilter.toLowerCase());
            }
            return true;
        });
        if (files == null) return new Stats(0, 0, 0, 0, 0, 0);
        Arrays.sort(files);

        int copies = (int) Math.floor(multiplier);
        if (copies < 1) copies = 1;

        double fraction = multiplier - Math.floor(multiplier);
        fraction = Math.round(fraction * 1000.0) / 1000.0;
        double fileRatio = (fraction > 0.0001) ? fraction : 1.0;

        List<File> eligibleFiles = new ArrayList<>();
        for (File file : files) {
            boolean synthetic = file.getName().contains(SYNTH_TAG);
            if (synthetic && !includeSynth) continue;
            eligibleFiles.add(file);
        }

        if (fileRatio < 1.0) {
            java.util.Collections.shuffle(eligibleFiles, new Random());
            int selectCount = (int) Math.round(eligibleFiles.size() * fileRatio);
            if (selectCount < 1 && !eligibleFiles.isEmpty() && fileRatio > 0) {
                selectCount = 1;
            }
            if (selectCount < eligibleFiles.size()) {
                eligibleFiles = new ArrayList<>(eligibleFiles.subList(0, selectCount));
            }
        }

        int filesIn = 0, filesOut = 0, windowsIn = 0, windowsOut = 0, skipped = 0, fromSynth = 0;

        for (File file : eligibleFiles) {
            boolean synthetic = file.getName().contains(SYNTH_TAG);

            Recording rec = read(file);
            if (rec == null) continue;
            if (rec.type() != CheckType.AIM || rec.windows().isEmpty()) {
                skipped++;
                continue;
            }

            filesIn++;
            windowsIn += rec.windows().size();
            if (synthetic) fromSynth++;

            String base = file.getName().substring(0, file.getName().length() - 4);
            Random rnd = new Random(file.getName().hashCode() * 1_000_003L + System.nanoTime());

            double fileStep = latticeStep(rec.windows());

            boolean cheat = file.getName().contains("cheat");
            for (int k = 1; k <= copies; k++) {

                double speed = cheat ? 0.65 + rnd.nextDouble() * 0.75 : 0.75 + rnd.nextDouble() * 0.55;
                double grid = cheat ? 0.8 + rnd.nextDouble() * 0.6 : 0.85 + rnd.nextDouble() * 0.4;

                List<double[][]> variants = new ArrayList<>(rec.windows().size());
                for (double[][] seq : rec.windows()) {
                    variants.add(augment(seq, cheat, rnd, fileStep, speed, grid));
                }
                String name = base + SYNTH_TAG + k + "_" + System.currentTimeMillis() + "_" + k + ".bin";
                write(seqDir.resolve(name), rec.type(), variants);
                filesOut++;
                windowsOut += variants.size();
            }
        }

        return new Stats(filesIn, filesOut, windowsIn, windowsOut, skipped, fromSynth);
    }

    public static Stats generate(Path seqDir, int perFile, boolean includeSynth) throws IOException {
        return generate(seqDir, (double) perFile, includeSynth);
    }

    static double[][] augment(double[][] src, boolean cheat, Random rnd, double fileStep,
                              double speed, double grid) {
        double[][] s = copy(src);
        int ch = s[0].length;
        double ay = meanAbs(s, 0);
        double ap = ch > 1 ? meanAbs(s, 1) : 0;

        double baseStep = fileStep > 1e-9 ? fileStep : latticeStep(java.util.Collections.singletonList(s));

        scale(s, 0, speed);
        if (ch > 1) scale(s, 1, speed);

        double gamma = cheat ? 1.05 + rnd.nextDouble() * 0.45 : 0.75 + rnd.nextDouble() * 0.6;
        repower(s, 0, ay, gamma);
        if (ch > 1) repower(s, 1, ap, gamma);

        if (rnd.nextDouble() < 0.6) {
            smooth(s, 0);
            if (ch > 1) smooth(s, 1);
        }

        double step = baseStep * speed * grid;

        jitter(s, 0, step, cheat ? 0.15 : 0.45, rnd);
        if (ch > 1) jitter(s, 1, step, cheat ? 0.15 : 0.45, rnd);

        if (rnd.nextDouble() < 0.5) dropout(s, rnd);

        if (rnd.nextDouble() < 0.5) shift(s, 1 + rnd.nextInt(3), ch);

        snap(s, 0, step);
        if (ch > 1) snap(s, 1, step);

        return s;
    }

    private record Recording(CheckType type, List<double[][]> windows) {}

    private static Recording read(File file) {
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(file.toPath())))) {
            int magic = in.readInt();
            if (magic != SEQ_MAGIC && magic != SEQ_MAGIC_V2) return null;
            CheckType type = CheckType.fromString(in.readUTF());
            int count = in.readInt();
            int seqLen = in.readInt();
            int channels = magic == SEQ_MAGIC ? in.readInt() : 2;
            int featCount = in.readInt();
            if (seqLen != HybridNeuralModel.SEQ_LEN) return null;
            if (featCount != HybridNeuralModel.FEATURE_COUNT
                    && featCount != HybridNeuralModel.BASE_FEATURE_COUNT) return null;
            if (channels <= 0 || channels > 64) return null;

            List<double[][]> windows = new ArrayList<>(Math.max(0, count));
            for (int i = 0; i < count; i++) {
                for (int j = 0; j < featCount; j++) in.readDouble();
                double[][] seq = new double[seqLen][HybridNeuralModel.CHANNELS];
                for (int t = 0; t < seqLen; t++) {
                    for (int c = 0; c < channels; c++) {
                        double v = in.readDouble();
                        if (c < HybridNeuralModel.CHANNELS) seq[t][c] = v;
                    }
                }
                windows.add(seq);
            }
            return new Recording(type, windows);
        } catch (Exception e) {
            return null;
        }
    }

    private static void write(Path file, CheckType type, List<double[][]> windows) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            out.writeInt(SEQ_MAGIC);
            out.writeUTF(type.name());
            out.writeInt(windows.size());
            out.writeInt(HybridNeuralModel.SEQ_LEN);
            out.writeInt(HybridNeuralModel.CHANNELS);
            out.writeInt(HybridNeuralModel.FEATURE_COUNT);
            for (double[][] seq : windows) {
                double[] feat = DataManager.augment(baseFeatures(seq, type), seq);
                for (int j = 0; j < HybridNeuralModel.FEATURE_COUNT; j++) out.writeDouble(feat[j]);
                for (int t = 0; t < HybridNeuralModel.SEQ_LEN; t++) {
                    double[] tick = t < seq.length ? seq[t] : null;
                    for (int c = 0; c < HybridNeuralModel.CHANNELS; c++) {
                        out.writeDouble(tick == null || c >= tick.length ? 0.0 : tick[c]);
                    }
                }
            }
        }
    }

    private static double[] baseFeatures(double[][] seq, CheckType type) {
        List<AimSnapshot> history = new ArrayList<>(seq.length);
        for (double[] tick : seq) {
            double dy = tick.length > 0 ? tick[0] : 0;
            double dp = tick.length > 1 ? tick[1] : 0;
            history.add(new AimSnapshot(0L, 0f, 0f, (float) dy, (float) dp));
        }
        return FeatureExtractor.extract(history, null, null, null, null, null, type);
    }

    private static double[][] copy(double[][] src) {
        double[][] out = new double[src.length][];
        for (int i = 0; i < src.length; i++) out[i] = src[i].clone();
        return out;
    }

    private static void scale(double[][] s, int c, double k) {
        for (double[] row : s) row[c] *= k;
    }

    private static void repower(double[][] s, int c, double a, double g) {
        if (a < 1e-9) return;
        for (double[] row : s) {
            double v = Math.abs(row[c]) / a;
            row[c] = Math.signum(row[c]) * a * Math.pow(v, g);
        }
    }

    private static void smooth(double[][] s, int c) {
        double[] v = new double[s.length];
        for (int i = 0; i < s.length; i++) v[i] = s[i][c];
        for (int i = 0; i < s.length; i++) {
            double l = i > 0 ? v[i - 1] : v[i];
            double r = i + 1 < s.length ? v[i + 1] : v[i];
            s[i][c] = 0.25 * l + 0.5 * v[i] + 0.25 * r;
        }
    }

    private static double latticeStep(List<double[][]> windows) {
        List<Double> vals = new ArrayList<>();
        for (double[][] s : windows) {
            for (double[] row : s) {
                for (int c = 0; c < Math.min(2, row.length); c++) {
                    double v = Math.abs(row[c]);

                    if (v >= 0.005) vals.add(v);
                }
            }
        }
        if (vals.isEmpty()) return 0.0;
        vals.sort(Double::compare);

        int limit = Math.min(vals.size(), 96);
        double best = 0.0;
        double bestCoverage = 0.0;

        for (int i = 0; i < limit; i++) {
            double cand = vals.get(i);
            if (cand < 1e-9) continue;
            int ok = 0;
            for (double v : vals) {
                double m = v / cand;
                if (Math.abs(m - Math.round(m)) < 0.08) ok++;
            }
            double coverage = (double) ok / vals.size();
            if (coverage >= 0.85) return cand;
            if (coverage > bestCoverage) {
                bestCoverage = coverage;
                best = cand;
            }
        }

        return bestCoverage >= 0.3 ? best : 0.0;
    }

    private static void snap(double[][] s, int c, double step) {
        if (step < 1e-9) return;
        for (double[] row : s) row[c] = Math.round(row[c] / step) * step;
    }

    private static void jitter(double[][] s, int c, double step, double chance, Random rnd) {
        if (step < 1e-9) return;
        for (double[] row : s) {
            if (rnd.nextDouble() >= chance) continue;
            row[c] += (rnd.nextInt(3) - 1) * step;
        }
    }

    private static void dropout(double[][] s, Random rnd) {
        int n = 1 + rnd.nextInt(Math.max(1, s.length / 20));
        for (int i = 0; i < n; i++) {
            Arrays.fill(s[rnd.nextInt(s.length)], 0);
        }
    }

    private static void shift(double[][] s, int by, int ch) {
        double[][] out = new double[s.length][];
        for (int i = 0; i < s.length; i++) out[i] = s[(i + by) % s.length].clone();
        for (int i = 0; i < s.length; i++) System.arraycopy(out[i], 0, s[i], 0, ch);
    }

    private static double meanAbs(double[][] s, int c) {
        double sum = 0;
        for (double[] row : s) sum += Math.abs(row[c]);
        return sum / s.length;
    }
}
