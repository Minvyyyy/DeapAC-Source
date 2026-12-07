package ru.mevir.nyashac.data;

import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.ml.AimForensics;
import ru.mevir.nyashac.ml.BaseNeuralModel;
import ru.mevir.nyashac.ml.HybridNeuralModel;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class DataManager {

    private final Path dataDir;
    private final Path seqDir;
    private final NyashAC plugin;

    public DataManager(NyashAC plugin) {
        this.plugin = plugin;
        this.dataDir = plugin.getDataFolder().toPath().resolve("data");
        this.seqDir = dataDir.resolve("seq");
        try {
            Files.createDirectories(dataDir);
            Files.createDirectories(seqDir);
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to create data directory: " + e.getMessage());
        }
    }

    public void saveSession(RecordingSession session) throws IOException {
        boolean isPro = session.isPro();
        String filePrefix = isPro ? "pro_" : "";
        String label = session.isCheat() ? "CHEAT" : "LEGIT";
        String type = session.getCheckType().name();
        String custom = session.getCustomName();
        String filename;
        if (custom != null && !custom.isBlank()) {
            if (custom.toLowerCase().startsWith(label.toLowerCase() + "_" + type.toLowerCase())) {
                filename = String.format("%s%s.csv", filePrefix, custom);
            } else {
                filename = String.format("%s%s_%s_%s.csv", filePrefix, label.toLowerCase(), type.toLowerCase(), custom);
            }
        } else {
            filename = String.format("%s%s_%s_%s_%d.csv",
                    filePrefix,
                    label.toLowerCase(),
                    type.toLowerCase(),
                    session.getPlayerName(),
                    System.currentTimeMillis());
        }
        Path file = dataDir.resolve(filename);

        try (BufferedWriter writer = Files.newBufferedWriter(file)) {
            writer.write(String.format("LABEL:%s,TYPE:%s", label, type));
            writer.newLine();
            for (double[] features : session.getSamples()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < features.length; i++) {
                    if (i > 0) sb.append(',');
                    sb.append(features[i]);
                }
                writer.write(sb.toString());
                writer.newLine();
            }
        }

        if (session.hasSequences()) {
            String seqFilename;
            if (custom != null && !custom.isBlank()) {
                if (custom.toLowerCase().startsWith(label.toLowerCase() + "_" + type.toLowerCase())) {
                    seqFilename = String.format("%sseq_%s.bin", filePrefix, custom);
                } else {
                    seqFilename = String.format("%sseq_%s_%s_%s.bin", filePrefix, label.toLowerCase(), type.toLowerCase(), custom);
                }
            } else {
                seqFilename = String.format("%sseq_%s_%s_%s_%d.bin",
                        filePrefix,
                        session.isCheat() ? "cheat" : "legit",
                        type.toLowerCase(),
                        session.getPlayerName(),
                        System.currentTimeMillis());
            }
            Path seqFile = seqDir.resolve(seqFilename);
            try (DataOutputStream out = new DataOutputStream(
                    new java.io.BufferedOutputStream(Files.newOutputStream(seqFile)))) {
                out.writeInt(SEQ_MAGIC);
                out.writeUTF(type);
                out.writeInt(session.getSequences().size());
                out.writeInt(HybridNeuralModel.SEQ_LEN);
                out.writeInt(HybridNeuralModel.CHANNELS);
                out.writeInt(HybridNeuralModel.FEATURE_COUNT);
                java.util.List<double[]> feats = session.getSamples();
                for (int idx = 0; idx < session.getSequences().size(); idx++) {
                    double[][] seq = session.getSequences().get(idx);
                    double[] feat = augment(idx < feats.size() ? feats.get(idx) : null, seq);
                    for (int j = 0; j < HybridNeuralModel.FEATURE_COUNT; j++) {
                        out.writeDouble(feat[j]);
                    }
                    for (int t = 0; t < HybridNeuralModel.SEQ_LEN; t++) {
                        double[] tick = (seq != null && t < seq.length) ? seq[t] : null;
                        for (int c = 0; c < HybridNeuralModel.CHANNELS; c++) {
                            out.writeDouble(tick == null || c >= tick.length ? 0.0 : tick[c]);
                        }
                    }
                }
            }
        }
    }

    private static final int SEQ_MAGIC = 0x53455133;
    private static final int SEQ_MAGIC_V2 = 0x53455132;

    public static double[] augment(double[] base, double[][] seq) {
        double[] out = new double[HybridNeuralModel.FEATURE_COUNT];
        for (int i = 0; i < HybridNeuralModel.BASE_FEATURE_COUNT; i++) {
            out[i] = base != null && i < base.length ? base[i] : 0.0;
        }
        double[][] zeros = new double[HybridNeuralModel.SEQ_LEN][HybridNeuralModel.CHANNELS];
        double[] extra = AimForensics.extract(seq != null ? seq : zeros);
        int n = Math.min(extra.length, HybridNeuralModel.FEATURE_COUNT - HybridNeuralModel.BASE_FEATURE_COUNT);
        System.arraycopy(extra, 0, out, HybridNeuralModel.BASE_FEATURE_COUNT, n);
        return out;
    }

    public static boolean isProFile(String name) {
        String n = name.toLowerCase();
        return n.startsWith("pro_") || n.startsWith("mas_");
    }

    private static String stripTierPrefix(String name) {
        String n = name.toLowerCase();
        if (n.startsWith("pro_")) return name.substring(4);
        if (n.startsWith("mas_")) return name.substring(4);
        return name;
    }

    public record CopyResult(int csvFiles, int seqFiles, int windows, int skipped, String from, String to) {}

    public CopyResult copyDataset(boolean fromPro, boolean toPro, CheckType filterType) throws IOException {
        String from = fromPro ? "Pro" : "Mini";
        String to = toPro ? "Pro" : "Mini";
        if (fromPro == toPro) return new CopyResult(0, 0, 0, 0, from, to);

        String dstPrefix = toPro ? "pro_" : "";
        String cat = filterType == null ? null : filterType.name().toLowerCase();

        int csvFiles = 0, seqFiles = 0, windows = 0, skipped = 0;

        java.util.Set<String> csvPrints = fingerprints(dataDir, toPro);
        java.util.Set<String> binPrints = fingerprints(seqDir, toPro);

        File[] csvs = dataDir.toFile().listFiles((d, n) -> n.endsWith(".csv"));
        if (csvs != null) {
            for (File f : csvs) {
                if (isProFile(f.getName()) != fromPro) continue;
                if (!matchesCategory(f.getName(), cat)) continue;
                Path dst = dataDir.resolve(dstPrefix + stripTierPrefix(f.getName()));
                String fp = fingerprint(f.toPath());
                if (Files.exists(dst) || csvPrints.contains(fp)) {
                    skipped++;
                    csvPrints.add(fp);
                    continue;
                }
                Files.copy(f.toPath(), dst);
                csvPrints.add(fp);
                csvFiles++;
            }
        }

        File[] bins = seqDir.toFile().listFiles((d, n) -> n.endsWith(".bin"));
        if (bins != null) {
            for (File f : bins) {
                if (isProFile(f.getName()) != fromPro) continue;
                if (!matchesCategory(f.getName(), cat)) continue;
                Path dst = seqDir.resolve(dstPrefix + stripTierPrefix(f.getName()));
                String fp = fingerprint(f.toPath());
                if (Files.exists(dst) || binPrints.contains(fp)) {
                    skipped++;
                    binPrints.add(fp);
                    continue;
                }
                Files.copy(f.toPath(), dst);
                binPrints.add(fp);
                seqFiles++;
                windows += countWindows(f);
            }
        }

        return new CopyResult(csvFiles, seqFiles, windows, skipped, from, to);
    }

    private static String fingerprint(Path path) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream in = new java.io.BufferedInputStream(Files.newInputStream(path), 1 << 16)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {

            try {
                return "size:" + Files.size(path);
            } catch (IOException ignored) {
                return "unknown:" + path.getFileName();
            }
        }
    }

    private static java.util.Set<String> fingerprints(Path dir, boolean pro) {
        java.util.Set<String> out = new java.util.HashSet<>();
        File[] files = dir.toFile().listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (!f.isFile()) continue;
            if (isProFile(f.getName()) != pro) continue;
            out.add(fingerprint(f.toPath()));
        }
        return out;
    }

    private static boolean matchesCategory(String name, String cat) {
        if (cat == null) return true;
        String n = name.toLowerCase();
        return n.startsWith(cat + "_") || n.startsWith("seq_" + cat)
                || n.contains("_" + cat + "_") || n.contains("_" + cat + ".");
    }

    private static int countWindows(File bin) {
        try (DataInputStream in = new DataInputStream(
                new java.io.BufferedInputStream(Files.newInputStream(bin.toPath())))) {
            int magic = in.readInt();
            if (magic != SEQ_MAGIC && magic != SEQ_MAGIC_V2) return 0;
            in.readUTF();
            return Math.max(0, in.readInt());
        } catch (Exception e) {
            return 0;
        }
    }

    public SequenceData loadSequences(CheckType filterType) throws IOException {
        return loadSequences(filterType, false);
    }

    public SequenceData loadSequences(CheckType filterType, boolean isPro) throws IOException {
        List<double[][]> seqs = new ArrayList<>();
        List<double[]> feats = new ArrayList<>();
        List<Integer> labels = new ArrayList<>();
        List<String> groups = new ArrayList<>();

        File[] files = seqDir.toFile().listFiles((dir, name) -> name.endsWith(".bin"));
        if (files == null || files.length == 0) {
            return new SequenceData(new double[0][][], new double[0][], new int[0], new String[0]);
        }

        for (File file : files) {
            String name = file.getName();
            if (isPro != isProFile(name)) continue;

            boolean cheatFile = name.toLowerCase().contains("cheat");
            try (DataInputStream in = new DataInputStream(
                    new java.io.BufferedInputStream(Files.newInputStream(file.toPath())))) {
                int magic = in.readInt();
                if (magic != SEQ_MAGIC && magic != SEQ_MAGIC_V2) continue;
                CheckType fileType = CheckType.fromString(in.readUTF());
                int count = in.readInt();
                int seqLen = in.readInt();
                int channels = magic == SEQ_MAGIC ? in.readInt() : 2;
                int featCount = in.readInt();
                if (seqLen != HybridNeuralModel.SEQ_LEN) continue;
                if (featCount != HybridNeuralModel.FEATURE_COUNT
                        && featCount != HybridNeuralModel.BASE_FEATURE_COUNT) continue;
                if (channels <= 0 || channels > 64) continue;
                if (filterType != null && fileType != filterType) continue;

                for (int i = 0; i < count; i++) {
                    double[] feat = new double[featCount];
                    for (int j = 0; j < featCount; j++) feat[j] = in.readDouble();
                    double[][] seq = new double[seqLen][HybridNeuralModel.CHANNELS];
                    for (int t = 0; t < seqLen; t++) {
                        for (int c = 0; c < channels; c++) {
                            double v = in.readDouble();
                            if (c < HybridNeuralModel.CHANNELS) seq[t][c] = v;
                        }
                    }
                    seqs.add(seq);

                    double[] base = feat;
                    if (featCount == HybridNeuralModel.FEATURE_COUNT) {
                        base = new double[HybridNeuralModel.BASE_FEATURE_COUNT];
                        System.arraycopy(feat, 0, base, 0,
                                Math.min(feat.length, HybridNeuralModel.BASE_FEATURE_COUNT));
                    }
                    feats.add(augment(base, seq));
                    labels.add(cheatFile ? 1 : 0);
                    groups.add(groupOf(file.getName()));
                }
            } catch (Exception ignored) {

            }
        }

        return new SequenceData(seqs.toArray(new double[0][][]),
                feats.toArray(new double[0][]),
                labels.stream().mapToInt(Integer::intValue).toArray(),
                groups.toArray(new String[0]));
    }

    public Path getSeqDir() {
        return seqDir;
    }

    public static String groupOf(String fileName) {
        int idx = fileName.indexOf("_syn");
        return idx < 0 ? fileName : fileName.substring(0, idx) + ".bin";
    }

    public int getSequenceSampleCount() {
        File[] files = seqDir.toFile().listFiles((dir, name) -> name.endsWith(".bin"));
        if (files == null || files.length == 0) return 0;
        int total = 0;
        for (File file : files) {
            try (DataInputStream in = new DataInputStream(
                    new java.io.BufferedInputStream(Files.newInputStream(file.toPath())))) {
                int magic = in.readInt();
                if (magic != SEQ_MAGIC && magic != SEQ_MAGIC_V2) continue;
                in.readUTF();
                total += Math.max(0, in.readInt());
            } catch (Exception ignored) {}
        }
        return total;
    }

    public record SequenceData(double[][][] sequences, double[][] features, int[] labels, String[] groups) {}

    public TrainingData loadData(CheckType filterType) throws IOException {
        return loadData(filterType, false);
    }

    public TrainingData loadData(CheckType filterType, boolean isPro) throws IOException {
        List<double[]> allFeatures = new ArrayList<>();
        List<Integer> allLabels = new ArrayList<>();

        File[] files = dataDir.toFile().listFiles((dir, name) -> name.endsWith(".csv"));
        if (files == null || files.length == 0) {
            return new TrainingData(new double[0][], new int[0]);
        }

        for (File file : files) {
            if (isPro != isProFile(file.getName())) continue;

            try (BufferedReader reader = Files.newBufferedReader(file.toPath())) {
                String header = reader.readLine();
                if (header == null || !header.startsWith("LABEL:")) continue;

                int label = header.contains("CHEAT") ? 1 : 0;
                CheckType fileType = CheckType.AIM;
                if (header.contains("TYPE:")) {
                    String[] parts = header.split(",");
                    for (String p : parts) {
                        if (p.startsWith("TYPE:")) {
                            fileType = CheckType.fromString(p.substring(5));
                        }
                    }
                }

                if (filterType != null && fileType != filterType) {
                    continue;
                }

                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) continue;
                    String[] parts = line.split(",");
                    double[] features = new double[BaseNeuralModel.INPUT_SIZE];
                    for (int i = 0; i < Math.min(parts.length, BaseNeuralModel.INPUT_SIZE); i++) {
                        features[i] = Double.parseDouble(parts[i].trim());
                    }
                    allFeatures.add(features);
                    allLabels.add(label);
                }
            }
        }

        double[][] featArr = allFeatures.toArray(new double[0][]);
        int[] labelArr = allLabels.stream().mapToInt(Integer::intValue).toArray();
        return new TrainingData(featArr, labelArr);
    }

    public int getFileCount() {
        File[] files = dataDir.toFile().listFiles((d, n) -> n.endsWith(".csv"));
        return files == null ? 0 : files.length;
    }

    public List<String> getDatasetFilenames() {
        File[] files = dataDir.toFile().listFiles((d, n) -> n.endsWith(".csv"));
        if (files == null) return List.of();
        List<String> list = new ArrayList<>();
        for (File f : files) list.add(f.getName());
        return list;
    }

    public int deleteTargetData(String target) {
        File[] files = dataDir.toFile().listFiles((d, n) -> n.endsWith(".csv"));
        if (files == null || files.length == 0) return 0;

        int deleted = 0;
        String query = target.toLowerCase().trim();

        for (File f : files) {
            String name = f.getName().toLowerCase();
            boolean match = false;
            if (query.equals("all") || query.equals("*")) {
                match = true;
            } else if (name.equals(query) || name.equals(query + ".csv")) {
                match = true;
            } else if (name.contains(query)) {
                match = true;
            }

            if (match && f.delete()) {
                deleted++;
            }
        }
        return deleted;
    }

    public int getTotalSamples() {
        return getDatasetSummary().getTotalSamples();
    }

    public static class DatasetSummary {
        public int aimLegitSamples = 0;
        public int aimCheatSamples = 0;
        public int attackLegitSamples = 0;
        public int attackCheatSamples = 0;
        public int blockLegitSamples = 0;
        public int blockCheatSamples = 0;
        public int totalFiles = 0;

        public int getTotalAim() { return aimLegitSamples + aimCheatSamples; }
        public int getTotalAttack() { return attackLegitSamples + attackCheatSamples; }
        public int getTotalBlock() { return blockLegitSamples + blockCheatSamples; }
        public int getTotalSamples() { return getTotalAim() + getTotalAttack() + getTotalBlock(); }
    }

    public DatasetSummary getDatasetSummary() {
        DatasetSummary summary = new DatasetSummary();
        File[] files = dataDir.toFile().listFiles((dir, name) -> name.endsWith(".csv"));
        if (files == null || files.length == 0) return summary;

        summary.totalFiles = files.length;
        for (File f : files) {
            try (BufferedReader reader = Files.newBufferedReader(f.toPath())) {
                String header = reader.readLine();
                if (header == null || !header.startsWith("LABEL:")) continue;

                boolean isCheat = header.contains("LABEL:CHEAT");
                CheckType type = CheckType.AIM;
                if (header.contains("TYPE:")) {
                    String[] parts = header.split(",");
                    for (String p : parts) {
                        if (p.startsWith("TYPE:")) {
                            type = CheckType.fromString(p.substring(5));
                        }
                    }
                }

                int count = 0;
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        count++;
                    }
                }

                if (type == CheckType.ATTACK) {
                    if (isCheat) summary.attackCheatSamples += count;
                    else summary.attackLegitSamples += count;
                } else if (type == CheckType.BLOCK) {
                    if (isCheat) summary.blockCheatSamples += count;
                    else summary.blockLegitSamples += count;
                } else {
                    if (isCheat) summary.aimCheatSamples += count;
                    else summary.aimLegitSamples += count;
                }
            } catch (Exception ignored) {}
        }
        return summary;
    }

    public record TrainingData(double[][] features, int[] labels) {}
}
