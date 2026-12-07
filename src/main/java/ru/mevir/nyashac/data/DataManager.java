package ru.mevir.nyashac.data;

import ru.mevir.nyashac.NyashAC;
import ru.mevir.nyashac.feature.AimForensics;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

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

    /** Агрегаты окна + кинематика прицела в один вектор модели. */
    public static double[] augment(double[] base, double[][] seq) {
        double[] extra;
        if (seq == null || seq.length == 0) {
            extra = new double[AimForensics.NAMES.length];
        } else {
            extra = AimForensics.extract(seq);
        }
        double[] out = new double[base != null ? base.length + extra.length : extra.length];
        int idx = 0;
        if (base != null) {
            for (int i = 0; i < base.length; i++) out[idx++] = base[i];
        }
        for (int i = 0; i < extra.length; i++) out[idx++] = extra[i];
        return out;
    }

    /** Pro-файл: новый префикс pro_ или унаследованный от MaS префикс mas_. */
    public static boolean isProFile(String name) {
        String n = name.toLowerCase();
        return n.startsWith("pro_") || n.startsWith("mas_");
    }

    public int getSequenceSampleCount() { return 0; }
    public List<String> getDatasetFilenames() { return new ArrayList<>(); }
    public DatasetSummary getDatasetSummary() { return new DatasetSummary(); }
    public int getFileCount() { return 0; }
    public int getTotalSamples() { return 0; }
    public Path getSeqDir() { return seqDir; }
    public void saveSession(Object session) {}
    public CopyResult copyDataset(boolean a, boolean b, Object filter) { return null; }
    public int deleteTargetData(String target) { return 0; }

    public record CopyResult(int csvFiles, int seqFiles, int windows, int skipped, String from, String to) {}

    public static class DatasetSummary {
        public int aimLegitSamples = 0;
        public int aimCheatSamples = 0;
        public int attackLegitSamples = 0;
        public int attackCheatSamples = 0;
        public int blockLegitSamples = 0;
        public int blockCheatSamples = 0;
        public int totalFiles = 0;

        public int getTotalSamples() { return aimLegitSamples + aimCheatSamples + attackLegitSamples + attackCheatSamples + blockLegitSamples + blockCheatSamples; }
        public int getTotalAim() { return aimLegitSamples + aimCheatSamples; }
        public int getTotalAttack() { return attackLegitSamples + attackCheatSamples; }
        public int getTotalBlock() { return blockLegitSamples + blockCheatSamples; }
    }
}