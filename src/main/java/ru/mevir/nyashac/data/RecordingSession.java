package ru.mevir.nyashac.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RecordingSession {

    private final String playerName;
    private final boolean cheat;
    private final CheckType checkType;
    private final String targetTier;
    private final String customName;
    private final long startTime;
    private final List<double[]> samples = new ArrayList<>();
    private final List<double[][]> sequences = new ArrayList<>();

    public RecordingSession(String playerName, boolean cheat, CheckType checkType) {
        this(playerName, cheat, checkType, "Mini", null);
    }

    public RecordingSession(String playerName, boolean cheat, CheckType checkType, String targetTier) {
        this(playerName, cheat, checkType, targetTier, null);
    }

    public RecordingSession(String playerName, boolean cheat, CheckType checkType, String targetTier, String customName) {
        this.playerName = playerName;
        this.cheat = cheat;
        this.checkType = checkType;
        this.targetTier = (targetTier != null
                && (targetTier.equalsIgnoreCase("pro") || targetTier.equalsIgnoreCase("mas"))) ? "Pro" : "Mini";
        this.customName = (customName != null && !customName.isBlank()) ? customName.trim().replaceAll("[^a-zA-Z0-9_-]", "_") : null;
        this.startTime = System.currentTimeMillis();
    }

    public String getCustomName() {
        return customName;
    }

    public void addSample(double[] featureVector) {
        samples.add(featureVector);
    }

    public void addSequence(double[][] sequence) {
        sequences.add(sequence);
    }

    public boolean hasSequences() {
        return !sequences.isEmpty();
    }

    public List<double[][]> getSequences() {
        return Collections.unmodifiableList(sequences);
    }

    public String getPlayerName() {
        return playerName;
    }

    public boolean isCheat() {
        return cheat;
    }

    public CheckType getCheckType() {
        return checkType;
    }

    public String getTargetTier() {
        return targetTier;
    }

    public boolean isPro() {
        return "Pro".equalsIgnoreCase(targetTier);
    }

    public long getStartTime() {
        return startTime;
    }

    public int getSampleCount() {
        return samples.size();
    }

    public List<double[]> getSamples() {
        return Collections.unmodifiableList(samples);
    }
}
