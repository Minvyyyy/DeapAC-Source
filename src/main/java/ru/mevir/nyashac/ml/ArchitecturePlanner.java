package ru.mevir.nyashac.ml;

public final class ArchitecturePlanner {

    public static final double DEFAULT_PARAMS_PER_SAMPLE = 2.0;
    public static final long DEFAULT_MIN_PARAMS = 600;
    public static final long DEFAULT_MAX_PARAMS = 250_000;

    private static final int MIN_C1 = 4, MIN_C2 = 4, MIN_HT = 2, MIN_HB = 2, MIN_FH = 2, MIN_DH = 2;
    private static final int MAX_C1 = 128, MAX_C2 = 256, MAX_HT = 128, MAX_HB = 128, MAX_FH = 128, MAX_DH = 256;

    private ArchitecturePlanner() {}

    public static long targetParameters(int samples, double paramsPerSample, long minParams, long maxParams) {
        double perSample = paramsPerSample > 0 ? paramsPerSample : DEFAULT_PARAMS_PER_SAMPLE;
        long want = Math.round(Math.max(1, samples) * perSample);
        long min = Math.max(1, minParams);
        long max = Math.max(min, maxParams);
        return Math.max(min, Math.min(max, want));
    }

    public static ModelShape plan(long targetParams) {
        ModelShape base = ModelShape.MINI;
        double lo = 0.05, hi = 48.0;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2;
            if (scale(base, mid).parameterCount() < targetParams) lo = mid;
            else hi = mid;
        }
        ModelShape low = scale(base, lo);
        ModelShape high = scale(base, hi);
        long dLow = Math.abs(low.parameterCount() - targetParams);
        long dHigh = Math.abs(high.parameterCount() - targetParams);
        return dLow <= dHigh ? low : high;
    }

    public static ModelShape plan(boolean ignored, long targetParams) {
        return plan(targetParams);
    }

    private static ModelShape scale(ModelShape base, double factor) {
        return new ModelShape(base.vocab,
                clamp(base.c1, factor, MIN_C1, MAX_C1),
                clamp(base.c2, factor, MIN_C2, MAX_C2),
                clamp(base.ht, factor, MIN_HT, MAX_HT),
                clamp(base.hb, factor, MIN_HB, MAX_HB),
                clamp(base.fh, factor, MIN_FH, MAX_FH),
                clamp(base.dh, factor, MIN_DH, MAX_DH));
    }

    private static int clamp(int base, double factor, int min, int max) {
        return Math.max(min, Math.min(max, (int) Math.round(base * factor)));
    }
}
