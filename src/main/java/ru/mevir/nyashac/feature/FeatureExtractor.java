package ru.mevir.nyashac.feature;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import ru.mevir.nyashac.data.AimSnapshot;
import ru.mevir.nyashac.data.CheckType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class FeatureExtractor {

    public static final int FEATURE_COUNT = 20;

    private FeatureExtractor() {}

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType,
                                   Entity target,
                                   Player player,
                                   List<Double> angleErrors,
                                   List<Vector> lockOffsets,
                                   List<Boolean> attackTicks,
                                   List<Integer> movementStates,
                                   List<Integer> pingValues) {
        return extract(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, blockTimestamps, placeToAttackDelays, checkType);
    }

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType,
                                   Entity target,
                                   Player player) {
        return extract(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, blockTimestamps, placeToAttackDelays, checkType);
    }

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType,
                                   List<Long> swingSkews,
                                   List<Integer> onTargetTicks,
                                   List<Double> halfWidthOffsets) {
        if (checkType == CheckType.ATTACK) {
            return extractAttackFeatures(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, swingSkews, onTargetTicks, halfWidthOffsets);
        } else if (checkType == CheckType.BLOCK) {
            return extractBlockFeatures(history, blockTimestamps, placeToAttackDelays);
        } else {
            return extractAimFeatures(history, checkType);
        }
    }

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType,
                                   List<Long> swingSkews,
                                   List<Double> hoverDurations) {
        List<Integer> ticksList = null;
        if (hoverDurations != null) {
            ticksList = new ArrayList<>();
            for (Double h : hoverDurations) {
                ticksList.add(h != null ? (int) Math.round(h / 50.0) : 0);
            }
        }
        return extract(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, blockTimestamps, placeToAttackDelays, checkType, swingSkews, ticksList, (List<Double>) null);
    }

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType,
                                   List<Long> swingSkews) {
        return extract(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, blockTimestamps, placeToAttackDelays, checkType, swingSkews, (List<Integer>) null, (List<Double>) null);
    }

    public static double[] extract(List<AimSnapshot> history,
                                   List<Long> attackTimestamps,
                                   List<Double> aimAnglesAtHits,
                                   List<Double> distancesAtHits,
                                   List<Long> blockTimestamps,
                                   List<Long> placeToAttackDelays,
                                   CheckType checkType) {
        return extract(history, attackTimestamps, aimAnglesAtHits, distancesAtHits, blockTimestamps, placeToAttackDelays, checkType, (List<Long>) null, (List<Integer>) null, (List<Double>) null);
    }

    public static double[] extract(List<AimSnapshot> history, CheckType checkType) {
        return extract(history, null, null, null, null, null, checkType, (List<Long>) null, (List<Integer>) null, (List<Double>) null);
    }

    public static boolean isLegacyCombat() {
        try {
            String v = org.bukkit.Bukkit.getBukkitVersion();
            return v != null && v.contains("1.8");
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static double[] extractAttackFeatures(List<AimSnapshot> history,
                                                 List<Long> attackTimestamps,
                                                 List<Double> aimAnglesAtHits,
                                                 List<Double> distancesAtHits,
                                                 List<Long> swingSkews,
                                                 List<Integer> onTargetTicksList,
                                                 List<Double> halfWidthOffsetsList) {
        double[] f = new double[FEATURE_COUNT];

        f[19] = isLegacyCombat() ? 2.5 : 2.0;

        int totalAttacks = (attackTimestamps != null) ? attackTimestamps.size() : 0;
        int confirmedHits = 0;
        if (distancesAtHits != null) {
            for (Double d : distancesAtHits) {
                if (d != null && d > 0.1) confirmedHits++;
            }
        }

        List<Integer> hitIndices = new ArrayList<>();
        if (attackTimestamps != null && !attackTimestamps.isEmpty() && history != null && !history.isEmpty()) {
            for (Long tHit : attackTimestamps) {
                int bestIdx = -1;
                long bestDiff = Long.MAX_VALUE;
                for (int i = 0; i < history.size(); i++) {
                    long diff = Math.abs(history.get(i).timestamp() - tHit);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestIdx = i;
                    }
                }
                if (bestIdx >= 0 && bestDiff <= 100L) {
                    hitIndices.add(bestIdx);
                }
            }
        }

        double meanOffsetInHalfWidths = 0.45;
        List<Double> offsets = new ArrayList<>();
        if (halfWidthOffsetsList != null && !halfWidthOffsetsList.isEmpty()) {
            double sumOff = 0;
            for (Double off : halfWidthOffsetsList) {
                if (off != null && off >= 0.0) {
                    offsets.add(off);
                    sumOff += off;
                }
            }
            if (!offsets.isEmpty()) meanOffsetInHalfWidths = sumOff / offsets.size();
        } else if (aimAnglesAtHits != null && !aimAnglesAtHits.isEmpty()) {
            double sumOff = 0;
            for (Double ang : aimAnglesAtHits) {
                if (ang != null && ang >= 0.0) {
                    double off = Math.min(2.0, ang / 5.5);
                    offsets.add(off);
                    sumOff += off;
                }
            }
            if (!offsets.isEmpty()) meanOffsetInHalfWidths = sumOff / offsets.size();
        }

        f[0] = offsets.isEmpty() ? -1.0 : meanOffsetInHalfWidths;

        f[1] = -1.0;

        double meanDecelRatio = 1.35;
        if (!hitIndices.isEmpty() && history != null) {
            double sumDecel = 0;
            int countDecel = 0;
            for (int idx : hitIndices) {
                AimSnapshot cur = history.get(idx);
                double speedAtHit = Math.sqrt(cur.deltaYaw() * cur.deltaYaw() + cur.deltaPitch() * cur.deltaPitch());
                double speedBefore = speedAtHit;
                if (idx >= 2) {
                    AimSnapshot p1 = history.get(idx - 1);
                    AimSnapshot p2 = history.get(idx - 2);
                    double sp1 = Math.sqrt(p1.deltaYaw() * p1.deltaYaw() + p1.deltaPitch() * p1.deltaPitch());
                    double sp2 = Math.sqrt(p2.deltaYaw() * p2.deltaYaw() + p2.deltaPitch() * p2.deltaPitch());
                    speedBefore = (sp1 + sp2) / 2.0;
                } else if (idx >= 1) {
                    AimSnapshot p1 = history.get(idx - 1);
                    speedBefore = Math.sqrt(p1.deltaYaw() * p1.deltaYaw() + p1.deltaPitch() * p1.deltaPitch());
                }
                double ratio = speedBefore / (speedAtHit + 0.15);
                sumDecel += ratio;
                countDecel++;
            }
            if (countDecel > 0) meanDecelRatio = sumDecel / countDecel;
        }
        f[2] = (!hitIndices.isEmpty() && history != null) ? meanDecelRatio : -1.0;

        double meanMotionKick = 0.0;
        if (!hitIndices.isEmpty() && history != null) {
            double sumKick = 0;
            int countKick = 0;
            for (int idx : hitIndices) {
                AimSnapshot cur = history.get(idx);
                double vHit = Math.sqrt(cur.deltaYaw() * cur.deltaYaw() + cur.deltaPitch() * cur.deltaPitch());
                double vBefore = vHit;
                if (idx >= 1) {
                    AimSnapshot p = history.get(idx - 1);
                    vBefore = Math.sqrt(p.deltaYaw() * p.deltaYaw() + p.deltaPitch() * p.deltaPitch());
                }
                double kick = Math.log((vHit + 0.10) / (vBefore + 0.10));
                sumKick += Math.max(-4.0, Math.min(4.0, kick));
                countKick++;
            }
            if (countKick > 0) meanMotionKick = sumKick / countKick;
        }
        f[3] = (!hitIndices.isEmpty() && history != null) ? meanMotionKick : -1.0;

        double clickSensorDisplacement = 2.4;
        double meanClickJitter = 0.0;
        double meanAngularVel = 0.0;
        if (!hitIndices.isEmpty() && history != null) {
            double sumJitter = 0;
            double sumVel = 0;
            for (int idx : hitIndices) {
                AimSnapshot cur = history.get(idx);
                double dY = cur.deltaYaw();
                double dP = cur.deltaPitch();
                sumVel += Math.sqrt(dY * dY + dP * dP);
                if (idx >= 2) {
                    AimSnapshot p1 = history.get(idx - 1);
                    AimSnapshot p2 = history.get(idx - 2);
                    double accY1 = dY - p1.deltaYaw();
                    double accP1 = dP - p1.deltaPitch();
                    double accY0 = p1.deltaYaw() - p2.deltaYaw();
                    double accP0 = p1.deltaPitch() - p2.deltaPitch();
                    sumJitter += Math.abs(accY1 - accY0) + Math.abs(accP1 - accP0);
                } else if (idx >= 1) {
                    AimSnapshot p1 = history.get(idx - 1);
                    sumJitter += Math.abs(dY - p1.deltaYaw()) + Math.abs(dP - p1.deltaPitch());
                }
            }
            meanClickJitter = sumJitter / hitIndices.size();
            meanAngularVel = sumVel / hitIndices.size();
        }
        if (history != null && history.size() >= 5) {
            double baseJerk = 0;
            int countBase = 0;
            for (int i = 2; i < history.size(); i++) {
                if (!hitIndices.contains(i)) {
                    AimSnapshot cur = history.get(i);
                    AimSnapshot p1 = history.get(i - 1);
                    AimSnapshot p2 = history.get(i - 2);
                    double accY1 = cur.deltaYaw() - p1.deltaYaw();
                    double accP1 = cur.deltaPitch() - p1.deltaPitch();
                    double accY0 = p1.deltaYaw() - p2.deltaYaw();
                    double accP0 = p1.deltaPitch() - p2.deltaPitch();
                    baseJerk += Math.abs(accY1 - accY0) + Math.abs(accP1 - accP0);
                    countBase++;
                }
            }
            if (countBase > 0) {
                baseJerk /= countBase;
                clickSensorDisplacement = meanClickJitter / (baseJerk + 0.05);
            }
        }

        f[4] = -1.0;

        double postHitFollowthrough = 0.50;
        int followCases = 0;
        if (!hitIndices.isEmpty() && history != null) {
            double sumDot = 0;
            int countDot = 0;
            for (int idx : hitIndices) {
                if (idx >= 1 && idx < history.size() - 1) {
                    AimSnapshot p = history.get(idx - 1);
                    AimSnapshot n = history.get(idx + 1);
                    double lenP = Math.sqrt(p.deltaYaw() * p.deltaYaw() + p.deltaPitch() * p.deltaPitch());
                    double lenN = Math.sqrt(n.deltaYaw() * n.deltaYaw() + n.deltaPitch() * n.deltaPitch());
                    if (lenP > 0.08 && lenN > 0.08) {
                        double dot = (p.deltaYaw() * n.deltaYaw() + p.deltaPitch() * n.deltaPitch()) / (lenP * lenN);
                        sumDot += dot;
                        countDot++;
                        followCases = countDot;
                    }
                }
            }
            if (countDot > 0) postHitFollowthrough = sumDot / countDot;
        }
        f[5] = followCases > 0 ? postHitFollowthrough : -1.0;

        double meanDistance = 2.8;
        if (distancesAtHits != null && !distancesAtHits.isEmpty()) {
            double sumDist = 0;
            int countDist = 0;
            for (Double d : distancesAtHits) {
                if (d != null && d > 0.1) {
                    sumDist += d;
                    countDist++;
                }
            }
            if (countDist > 0) meanDistance = sumDist / countDist;
        }
        f[6] = (distancesAtHits == null || distancesAtHits.isEmpty()) ? -1.0 : meanDistance;

        double depthVariance = 0.04;
        if (offsets.size() >= 2) {
            double sumSq = 0;
            for (double off : offsets) {
                double diff = off - meanOffsetInHalfWidths;
                sumSq += diff * diff;
            }
            depthVariance = sumSq / offsets.size();
        }
        f[7] = offsets.size() >= 2 ? depthVariance : -1.0;

        f[8] = -1.0;

        List<Double> intervals = new ArrayList<>();
        if (attackTimestamps != null && attackTimestamps.size() >= 2) {
            for (int i = 1; i < attackTimestamps.size(); i++) {
                double dt = (double) (attackTimestamps.get(i) - attackTimestamps.get(i - 1));
                if (dt >= 15.0) intervals.add(dt);
            }
        }
        double meanInt = 0, minInt = 0, delayCv = 0.20;
        if (!intervals.isEmpty()) {
            double sumInt = 0;
            minInt = intervals.get(0);
            for (double d : intervals) {
                sumInt += d;
                if (d < minInt) minInt = d;
            }
            meanInt = sumInt / intervals.size();
            double varInt = 0;
            for (double d : intervals) {
                double diff = d - meanInt;
                varInt += diff * diff;
            }
            double stdInt = Math.sqrt(varInt / intervals.size());
            delayCv = (meanInt > 0) ? (stdInt / meanInt) : 0.20;
        }
        f[9] = intervals.isEmpty() ? -1.0 : delayCv;

        double missRatio = 0.0;
        if (totalAttacks > 0) {
            int missedSwings = Math.max(0, totalAttacks - confirmedHits);
            missRatio = (double) missedSwings / totalAttacks;
        }
        f[10] = totalAttacks > 0 ? missRatio : -1.0;

        double swingAttackPacketSkew = 0.0;
        if (swingSkews != null && !swingSkews.isEmpty()) {
            double sumSkew = 0;
            for (Long skew : swingSkews) {
                if (skew != null) sumSkew += skew;
            }
            swingAttackPacketSkew = sumSkew / swingSkews.size();
        }
        f[11] = (swingSkews == null || swingSkews.isEmpty()) ? -1.0 : swingAttackPacketSkew;

        f[12] = intervals.isEmpty() ? -1.0 : meanInt;
        f[13] = intervals.isEmpty() ? -1.0 : minInt;
        f[14] = (!hitIndices.isEmpty() && history != null) ? meanAngularVel : -1.0;
        double maxVel = 0.0;
        if (!hitIndices.isEmpty() && history != null) {
            for (int idx : hitIndices) {
                AimSnapshot cur = history.get(idx);
                double sp = Math.sqrt(cur.deltaYaw() * cur.deltaYaw() + cur.deltaPitch() * cur.deltaPitch());
                if (sp > maxVel) maxVel = sp;
            }
        }
        f[15] = (!hitIndices.isEmpty() && history != null) ? maxVel : -1.0;

        double intervalEntropy = 0.0;
        if (!intervals.isEmpty()) {
            int buckets = 12;
            int[] hist = new int[buckets];
            for (double d : intervals) {
                int b = (int) Math.min(buckets - 1, Math.max(0, d / 25.0));
                hist[b]++;
            }
            double h = 0.0;
            for (int c : hist) {
                if (c == 0) continue;
                double p = (double) c / intervals.size();
                h -= p * (Math.log(p) / Math.log(2));
            }
            intervalEntropy = h / (Math.log(buckets) / Math.log(2));
        }
        f[16] = intervals.isEmpty() ? -1.0 : Math.max(0.0, Math.min(1.0, intervalEntropy));
        double strafeReversal = 0.0;
        if (!hitIndices.isEmpty() && history != null) {
            int revHits = 0;
            for (int idx : hitIndices) {
                if (idx >= 2) {
                    float curDY = history.get(idx).deltaYaw();
                    float prevDY = history.get(idx - 1).deltaYaw();
                    if ((curDY > 0.3f && prevDY < -0.3f) || (curDY < -0.3f && prevDY > 0.3f)) revHits++;
                }
            }
            strafeReversal = (double) revHits / hitIndices.size();
        }
        f[17] = hitIndices.isEmpty() ? -1.0 : strafeReversal;
        f[18] = (totalAttacks > 0) ? ((double) confirmedHits / totalAttacks) : 0.0;

        for (int i = 0; i < FEATURE_COUNT; i++) {
            if (Double.isNaN(f[i]) || Double.isInfinite(f[i])) {
                f[i] = 0.0;
            }
        }

        return f;
    }

    private static double[] extractBlockFeatures(List<AimSnapshot> history,
                                                List<Long> blockTimestamps,
                                                List<Long> placeToAttackDelays) {
        double[] f = new double[FEATURE_COUNT];
        f[19] = 3.0;

        int blockCount = (blockTimestamps != null) ? blockTimestamps.size() : 0;
        long durationMs = 2000L;
        if (history != null && history.size() >= 2) {
            long dt = history.get(history.size() - 1).timestamp() - history.get(0).timestamp();
            if (dt > 200) durationMs = dt;
        }

        f[0] = (blockCount * 1000.0) / durationMs;

        List<Double> intervals = new ArrayList<>();
        if (blockTimestamps != null && blockTimestamps.size() >= 2) {
            for (int i = 1; i < blockTimestamps.size(); i++) {
                double dt = (double) (blockTimestamps.get(i) - blockTimestamps.get(i - 1));
                if (dt >= 15.0) intervals.add(dt);
            }
        }

        if (!intervals.isEmpty()) {
            double sum = 0, min = intervals.get(0);
            for (double d : intervals) {
                sum += d;
                if (d < min) min = d;
            }
            double mean = sum / intervals.size();
            double var = 0;
            for (double d : intervals) {
                double diff = d - mean;
                var += diff * diff;
            }
            f[1] = mean;
            f[2] = min;
            f[3] = Math.sqrt(var / intervals.size());
            f[4] = f[3] / (mean + 1e-4);
        }

        if (placeToAttackDelays != null && !placeToAttackDelays.isEmpty()) {
            double sumD = 0, minD = placeToAttackDelays.get(0);
            for (long delay : placeToAttackDelays) {
                double d = (double) delay;
                sumD += d;
                if (d < minD) minD = d;
            }
            double meanD = sumD / placeToAttackDelays.size();
            double varD = 0;
            for (long delay : placeToAttackDelays) {
                double diff = delay - meanD;
                varD += diff * diff;
            }
            f[5] = meanD;
            f[6] = minD;
            f[7] = Math.sqrt(varD / placeToAttackDelays.size());
        }

        double[][] deltas = extractDeltas(history);
        f[14] = calculateMouseQuantizationScore(deltas[0], deltas[1]);
        double[] speeds = computeSpeedStats(history);
        f[15] = speeds[0];
        f[16] = speeds[1];
        f[17] = computeMicroTremor(history);

        for (int i = 0; i < FEATURE_COUNT; i++) {
            if (Double.isNaN(f[i]) || Double.isInfinite(f[i])) {
                f[i] = 0.0;
            }
        }
        return f;
    }

    public static double[] extractAimFeatures(List<AimSnapshot> history, CheckType checkType) {
        double[] f = new double[FEATURE_COUNT];
        double typeTag = (checkType != null) ? (double) checkType.getId() : 1.0;
        f[19] = typeTag;

        if (history == null || history.size() < 4) {
            return f;
        }

        int n = history.size();
        double[] dY = new double[n];
        double[] dP = new double[n];
        double[] absDY = new double[n];
        double[] absDP = new double[n];

        double sumAbsDY = 0;
        double sumAbsDP = 0;
        double sumDY = 0;
        double sumDP = 0;
        double maxDY = 0;
        double maxDP = 0;

        for (int i = 0; i < n; i++) {
            AimSnapshot s = history.get(i);
            double dy = s.deltaYaw();
            double dp = s.deltaPitch();

            while (dy > 180.0) dy -= 360.0;
            while (dy < -180.0) dy += 360.0;

            dY[i] = dy;
            dP[i] = dp;
            absDY[i] = Math.abs(dy);
            absDP[i] = Math.abs(dp);

            sumDY += dy;
            sumDP += dp;
            sumAbsDY += absDY[i];
            sumAbsDP += absDP[i];

            if (absDY[i] > maxDY) maxDY = absDY[i];
            if (absDP[i] > maxDP) maxDP = absDP[i];
        }

        f[0] = sumAbsDY / n;
        f[1] = sumAbsDP / n;
        f[2] = maxDY;
        f[3] = maxDP;

        double meanDY = sumDY / n;
        double meanDP = sumDP / n;
        double varDY = 0;
        double varDP = 0;
        for (int i = 0; i < n; i++) {
            double dyDiff = dY[i] - meanDY;
            double dpDiff = dP[i] - meanDP;
            varDY += dyDiff * dyDiff;
            varDP += dpDiff * dpDiff;
        }
        f[4] = Math.sqrt(varDY / n);
        f[5] = Math.sqrt(varDP / n);

        int accelCount = n - 1;
        double[] aY = new double[accelCount];
        double[] aP = new double[accelCount];
        double sumAbsAY = 0;
        double sumAbsAP = 0;
        double sumAY = 0;
        double sumAP = 0;
        double maxAY = 0;
        double maxAP = 0;

        for (int i = 0; i < accelCount; i++) {
            double ay = dY[i + 1] - dY[i];
            double ap = dP[i + 1] - dP[i];
            aY[i] = ay;
            aP[i] = ap;

            double absAY = Math.abs(ay);
            double absAP = Math.abs(ap);
            sumAbsAY += absAY;
            sumAbsAP += absAP;
            sumAY += ay;
            sumAP += ap;

            if (absAY > maxAY) maxAY = absAY;
            if (absAP > maxAP) maxAP = absAP;
        }

        f[6] = sumAbsAY / accelCount;
        f[7] = sumAbsAP / accelCount;
        f[8] = maxAY;
        f[9] = maxAP;

        double meanAY = sumAY / accelCount;
        double meanAP = sumAP / accelCount;
        double varAY = 0;
        double varAP = 0;
        for (int i = 0; i < accelCount; i++) {
            double ayDiff = aY[i] - meanAY;
            double apDiff = aP[i] - meanAP;
            varAY += ayDiff * ayDiff;
            varAP += apDiff * apDiff;
        }
        f[10] = Math.sqrt(varAY / accelCount);
        f[11] = Math.sqrt(varAP / accelCount);

        int jerkCount = accelCount - 1;
        if (jerkCount > 0) {
            double sumAbsJY = 0;
            double maxJY = 0;
            for (int i = 0; i < jerkCount; i++) {
                double jy = Math.abs(aY[i + 1] - aY[i]);
                sumAbsJY += jy;
                if (jy > maxJY) maxJY = jy;
            }
            f[12] = sumAbsJY / jerkCount;
            f[13] = maxJY;
        }

        f[14] = calculateMouseQuantizationScore(dY, dP);

        int flips = 0;
        int activeMoves = 0;
        for (int i = 1; i < n; i++) {
            if (absDY[i - 1] > 2.0 || absDY[i] > 2.0) {
                activeMoves++;
                if ((dY[i - 1] > 2.5 && dY[i] < -2.5) || (dY[i - 1] < -2.5 && dY[i] > 2.5)) {
                    flips++;
                }
            }
        }
        f[15] = (activeMoves > 0) ? ((double) flips / activeMoves) : 0.0;

        List<Double> ratios = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (absDY[i] > 0.5 && absDP[i] > 0.5) {
                ratios.add(absDY[i] / absDP[i]);
            }
        }
        if (ratios.size() >= 4) {
            double rSum = 0;
            for (double r : ratios) rSum += r;
            double rMean = rSum / ratios.size();
            double rVar = 0;
            for (double r : ratios) {
                double diff = r - rMean;
                rVar += diff * diff;
            }
            double rStd = Math.sqrt(rVar / ratios.size());
            double cv = (rMean > 1e-4) ? (rStd / rMean) : 1.0;
            f[16] = 1.0 / (1.0 + cv);
        } else {
            f[16] = 0.5;
        }

        double tremorSum = 0;
        int tremorCount = 0;
        for (int i = 1; i < n - 1; i++) {
            double highPass = dP[i] - 0.5 * (dP[i - 1] + dP[i + 1]);
            tremorSum += highPass * highPass;
            tremorCount++;
        }
        if (tremorCount > 0 && sumAbsDP > 0.1) {
            f[17] = Math.min(10.0, (tremorSum / tremorCount) / (sumAbsDP / n + 1e-3));
        } else {
            f[17] = 0.0;
        }

        int fastMoves = 0;
        int abruptStops = 0;
        for (int i = 0; i < n - 1; i++) {
            if (absDY[i] > 6.0) {
                fastMoves++;
                if (absDY[i + 1] < 0.15) {
                    abruptStops++;
                }
            }
        }
        f[18] = (fastMoves > 0) ? ((double) abruptStops / fastMoves) : 0.0;

        for (int i = 0; i < FEATURE_COUNT; i++) {
            if (Double.isNaN(f[i]) || Double.isInfinite(f[i])) {
                f[i] = 0.0;
            }
        }

        return f;
    }

    private static AimSnapshot findClosestSnapshot(List<AimSnapshot> history, long targetTime) {
        if (history == null || history.isEmpty()) return null;
        AimSnapshot best = history.get(0);
        long bestDiff = Math.abs(best.timestamp() - targetTime);
        for (int i = 1; i < history.size(); i++) {
            AimSnapshot s = history.get(i);
            long diff = Math.abs(s.timestamp() - targetTime);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }
        return best;
    }

    private static double computeAverageAngularSpeed(List<AimSnapshot> history) {
        if (history == null || history.isEmpty()) return 0.0;
        double sum = 0;
        for (AimSnapshot s : history) {
            sum += Math.sqrt(s.deltaYaw() * s.deltaYaw() + s.deltaPitch() * s.deltaPitch());
        }
        return sum / history.size();
    }

    private static double[] computeSpeedStats(List<AimSnapshot> history) {
        if (history == null || history.isEmpty()) return new double[]{0.0, 0.0};
        double sumY = 0, sumP = 0;
        for (AimSnapshot s : history) {
            sumY += Math.abs(s.deltaYaw());
            sumP += Math.abs(s.deltaPitch());
        }
        return new double[]{sumY / history.size(), sumP / history.size()};
    }

    private static double computeMicroTremor(List<AimSnapshot> history) {
        if (history == null || history.size() < 4) return 0.0;
        double tremorSum = 0;
        int tremorCount = 0;
        for (int i = 1; i < history.size() - 1; i++) {
            double highPass = history.get(i).deltaPitch() - 0.5 * (history.get(i - 1).deltaPitch() + history.get(i + 1).deltaPitch());
            tremorSum += highPass * highPass;
            tremorCount++;
        }
        return tremorCount > 0 ? (tremorSum / tremorCount) : 0.0;
    }

    private static double[][] extractDeltas(List<AimSnapshot> history) {
        if (history == null || history.isEmpty()) {
            return new double[][]{new double[0], new double[0]};
        }
        int n = history.size();
        double[] dY = new double[n];
        double[] dP = new double[n];
        for (int i = 0; i < n; i++) {
            AimSnapshot s = history.get(i);
            double dy = s.deltaYaw();
            while (dy > 180.0) dy -= 360.0;
            while (dy < -180.0) dy += 360.0;
            dY[i] = dy;
            dP[i] = s.deltaPitch();
        }
        return new double[][]{dY, dP};
    }

    private static double calculateMouseQuantizationScore(double[] dY, double[] dP) {
        if (dY == null || dP == null) return 1.0;
        List<Double> pitchList = new ArrayList<>();
        for (double v : dP) {
            double a = Math.abs(v);
            if (a > 0.005 && a < 45.0) {
                pitchList.add(a);
            }
        }

        if (pitchList.size() < 4) {
            return 1.0;
        }

        Set<Double> candSet = new LinkedHashSet<>();
        int pSize = pitchList.size();

        List<Double> sorted = new ArrayList<>(pitchList);
        Collections.sort(sorted);
        for (int i = 0; i < Math.min(5, sorted.size()); i++) {
            double v = sorted.get(i);
            if (v >= 0.008 && v <= 3.5) candSet.add(v);
            if (v / 2.0 >= 0.008) candSet.add(v / 2.0);
            if (v / 3.0 >= 0.008) candSet.add(v / 3.0);
        }

        for (int i = 0; i < pSize - 1; i++) {
            double v1 = pitchList.get(i);
            double v2 = pitchList.get(i + 1);
            double g = gcd(v1, v2);
            if (g >= 0.008 && g <= 3.5) candSet.add(g);

            double diff = Math.abs(v1 - v2);
            if (diff >= 0.008 && diff <= 3.5) candSet.add(diff);
        }

        double bestMatchRatio = 0.0;
        double bestAvgResidual = 1.0;
        double bestGcd = 0.0;

        for (double candidateG : candSet) {
            if (candidateG < 0.008 || candidateG > 3.5) continue;

            int matches = 0;
            double sumResidual = 0.0;

            for (double val : pitchList) {
                double steps = val / candidateG;
                double nearestInt = Math.round(steps);
                if (nearestInt < 1) continue;

                double residual = Math.abs(val - nearestInt * candidateG) / candidateG;
                sumResidual += Math.min(1.0, residual);

                if (residual < 0.06) {
                    matches++;
                }
            }

            double matchRatio = (double) matches / pSize;
            double avgResidual = sumResidual / pSize;

            if (matchRatio > bestMatchRatio || (Math.abs(matchRatio - bestMatchRatio) < 0.05 && avgResidual < bestAvgResidual)) {
                bestMatchRatio = matchRatio;
                bestAvgResidual = avgResidual;
                bestGcd = candidateG;
            }
        }

        if (bestGcd <= 0.005) {
            return 0.35;
        }

        List<Double> yawList = new ArrayList<>();
        for (double v : dY) {
            double a = Math.abs(v);
            if (a > 0.005 && a < 60.0) {
                yawList.add(a);
            }
        }

        double yawScore = 1.0;
        if (yawList.size() >= 4) {
            int yawMatches = 0;
            double yawSumRes = 0.0;
            for (double val : yawList) {
                double steps = val / bestGcd;
                double nearestInt = Math.round(steps);
                if (nearestInt < 1) continue;
                double residual = Math.abs(val - nearestInt * bestGcd) / bestGcd;
                yawSumRes += Math.min(1.0, residual);
                if (residual < 0.06) {
                    yawMatches++;
                }
            }
            double yawMatchRatio = (double) yawMatches / yawList.size();
            double yawAvgRes = yawSumRes / yawList.size();
            yawScore = Math.max(0.0, 1.0 - yawAvgRes) * (0.4 + 0.6 * yawMatchRatio);
        }

        double pitchScore = Math.max(0.0, 1.0 - bestAvgResidual) * (0.4 + 0.6 * bestMatchRatio);
        double finalScore = pitchScore * 0.5 + yawScore * 0.5;

        return Math.max(0.0, Math.min(1.0, finalScore));
    }

    private static double gcd(double a, double b) {
        if (a < b) {
            double t = a;
            a = b;
            b = t;
        }
        int limit = 40;
        while (b > 0.007 && limit-- > 0) {
            double r = a % b;
            a = b;
            b = r;
        }
        return a;
    }
}
