package ru.mevir.nyashac.feature;

public final class AimForensics {

    public static final String[] NAMES = {
            "meanAbsYaw", "sdYaw", "p95AbsYaw", "maxAbsYaw",
            "meanAbsPitch", "sdPitch", "pitchYawRatio",
            "zeroYaw", "zeroPitch", "repeatYaw",
            "signChangeYaw", "jerkYaw", "jerkRel",
            "ac1Yaw", "ac2Yaw", "ac3Yaw",
            "snapRate", "snapBackRate", "snapMagnitude",
            "gcdFit", "gcdStep", "entropyYaw",
            "longestZeroRun", "idleFraction",
            "trackCorr", "trackGain",
            "onTargetRate", "meanErrYawHit", "meanErrPitchHit",
            "errSdHit", "targetSwitchRate",
            "settleTicks", "overshootRate",
            "yawKurtosis", "dyawPitchCoupling", "activityBalance"
    };

    public static int size() {
        return NAMES.length;
    }

    public static double[] extract(double[][] seq) {
        int ch = seq[0].length;
        int start = 0;
        while (start < seq.length && seq[start][0] == 0 && seq[start][1] == 0) start++;
        int n = seq.length - start;
        if (n < 4) return new double[NAMES.length];
        double[] y = new double[n], p = new double[n], err = new double[n], ep = new double[n], hit = new double[n];
        for (int i = 0; i < n; i++) {
            double[] r = seq[start + i];
            y[i] = r[0];
            p[i] = ch > 1 ? r[1] : 0;
            err[i] = ch > 3 ? r[3] : 0;
            ep[i] = ch > 4 ? r[4] : 0;
            hit[i] = ch > 5 ? r[5] : 0;
        }

        double[] f = new double[NAMES.length];
        double ay = meanAbs(y), ap = meanAbs(p);
        f[0] = ay;
        f[1] = sd(y);
        f[2] = pctAbs(y, 0.95);
        f[3] = maxAbs(y);
        f[4] = ap;
        f[5] = sd(p);
        f[6] = ay < 1e-9 ? 0 : ap / ay;
        f[7] = zeroRate(y);
        f[8] = zeroRate(p);
        f[9] = repeatRate(y);
        f[10] = signChangeRate(y);
        f[11] = jerkSd(y);
        f[12] = ay < 1e-9 ? 0 : f[11] / ay;
        f[13] = autocorr(y, 1);
        f[14] = autocorr(y, 2);
        f[15] = autocorr(y, 3);

        int snaps = 0, snapsBack = 0;
        for (int i = 0; i < n; i++) {
            if (Math.abs(y[i]) > 25) {
                snaps++;
                if (i + 2 < n && y[i] * y[i + 1] < 0 && Math.abs(y[i + 1]) > 12) snapsBack++;
            }
        }
        f[16] = (double) snaps / n;
        f[17] = snaps == 0 ? 0 : (double) snapsBack / snaps;
        f[18] = snaps == 0 ? 0 : meanAbsAbove(y, 25);

        double[] gcd = gcdFit(y);
        f[19] = gcd[0];
        f[20] = gcd[1];
        f[21] = entropy(y, 16);

        f[22] = longestZeroRun(y) / (double) n;
        f[23] = (double) countAbsBelow(y, 1e-9) / n;

        double[] tr = tracking(y, err, hit);
        f[24] = tr[0];
        f[25] = tr[1];
        f[26] = mean(hit);
        f[27] = meanAbsOnHit(err, hit);
        f[28] = meanAbsOnHit(ep, hit);
        f[29] = sdOnHit(err, hit);
        f[30] = targetSwitches(err) / (double) n;
        f[31] = settleTicks(err);
        f[32] = overshootRate(err);
        f[33] = kurtosis(y);
        f[34] = coupling(y, p);
        f[35] = activityBalance(y);
        return f;
    }

    private static double mean(double[] v) {
        if (v.length == 0) return 0;
        double s = 0;
        for (double x : v) s += x;
        return s / v.length;
    }

    private static double meanAbs(double[] v) {
        double s = 0;
        for (double x : v) s += Math.abs(x);
        return v.length == 0 ? 0 : s / v.length;
    }

    private static double sd(double[] v) {
        if (v.length < 2) return 0;
        double m = mean(v), s = 0;
        for (double x : v) s += (x - m) * (x - m);
        return Math.sqrt(s / v.length);
    }

    private static double maxAbs(double[] v) {
        double m = 0;
        for (double x : v) m = Math.max(m, Math.abs(x));
        return m;
    }

    private static double pctAbs(double[] v, double q) {
        if (v.length == 0) return 0;
        double[] c = new double[v.length];
        for (int i = 0; i < v.length; i++) c[i] = Math.abs(v[i]);
        java.util.Arrays.sort(c);
        return c[Math.min(c.length - 1, (int) Math.round(q * (c.length - 1)))];
    }

    private static double zeroRate(double[] v) {
        return (double) countAbsBelow(v, 1e-9) / Math.max(1, v.length);
    }

    private static int countAbsBelow(double[] v, double lim) {
        int z = 0;
        for (double x : v) if (Math.abs(x) < lim) z++;
        return z;
    }

    private static double repeatRate(double[] v) {
        int r = 0;
        for (int i = 1; i < v.length; i++) if (Math.abs(v[i] - v[i - 1]) < 0.01) r++;
        return v.length < 2 ? 0 : (double) r / (v.length - 1);
    }

    private static double signChangeRate(double[] v) {
        int r = 0, tot = 0;
        for (int i = 1; i < v.length; i++) {
            if (Math.abs(v[i]) < 1e-9 || Math.abs(v[i - 1]) < 1e-9) continue;
            tot++;
            if (v[i] * v[i - 1] < 0) r++;
        }
        return tot == 0 ? 0 : (double) r / tot;
    }

    private static double jerkSd(double[] v) {
        if (v.length < 3) return 0;
        double[] d = new double[v.length - 2];
        for (int i = 2; i < v.length; i++) d[i - 2] = v[i] - 2 * v[i - 1] + v[i - 2];
        return sd(d);
    }

    private static double autocorr(double[] v, int lag) {
        if (v.length <= lag + 2) return 0;
        double m = mean(v), num = 0, den = 0;
        for (int i = 0; i < v.length; i++) den += (v[i] - m) * (v[i] - m);
        for (int i = lag; i < v.length; i++) num += (v[i] - m) * (v[i - lag] - m);
        return den < 1e-12 ? 0 : num / den;
    }

    private static double meanAbsAbove(double[] v, double lim) {
        double s = 0;
        int c = 0;
        for (double x : v) if (Math.abs(x) > lim) { s += Math.abs(x); c++; }
        return c == 0 ? 0 : s / c;
    }

    private static double[] gcdFit(double[] v) {
        double bestFit = 0, bestStep = 0;
        for (double step = 0.05; step <= 0.55; step += 0.05) {
            int hit = 0, tot = 0;
            for (double x : v) {
                double a = Math.abs(x);
                if (a < 1e-6 || a > 40) continue;
                tot++;
                double r = Math.abs(a / step - Math.round(a / step));
                if (r < 0.12) hit++;
            }
            double fit = tot < 8 ? 0 : (double) hit / tot;
            if (fit > bestFit) { bestFit = fit; bestStep = step; }
        }
        return new double[]{bestFit, bestStep};
    }

    private static double entropy(double[] v, int bins) {
        int[] h = new int[bins];
        for (double x : v) {
            double a = Math.abs(x);
            int b = (int) Math.min(bins - 1, Math.log1p(a) / Math.log1p(120.0) * bins);
            h[b]++;
        }
        double e = 0;
        for (int c : h) {
            if (c == 0) continue;
            double p = (double) c / v.length;
            e -= p * Math.log(p) / Math.log(2);
        }
        return e / Math.log(bins) / Math.log(2) * Math.log(2) / Math.log(2);
    }

    private static double longestZeroRun(double[] v) {
        int best = 0, cur = 0;
        for (double x : v) {
            if (Math.abs(x) < 1e-9) { cur++; best = Math.max(best, cur); } else cur = 0;
        }
        return best;
    }

    private static double[] tracking(double[] y, double[] err, double[] hit) {
        int n = Math.min(y.length, err.length);
        int used = 0;
        double sy = 0, se = 0, sxy = 0, syy = 0, see = 0, gainNum = 0, gainDen = 0;
        for (int i = 0; i < n; i++) {
            if (hit[i] <= 0) continue;
            used++;
            sy += y[i];
            se += -err[i];
            sxy += y[i] * -err[i];
            syy += y[i] * y[i];
            see += err[i] * err[i];
            gainNum += y[i] * -err[i];
            gainDen += err[i] * err[i];
        }
        if (used < 4) return new double[2];
        double cov = sxy / used - (sy / used) * (se / used);
        double vy = syy / used - (sy / used) * (sy / used);
        double ve = see / used - (se / used) * (se / used);
        double corr = (vy < 1e-12 || ve < 1e-12) ? 0 : cov / Math.sqrt(vy * ve);
        double gain = gainDen < 1e-9 ? 0 : gainNum / gainDen;
        return new double[]{corr, gain};
    }

    private static double meanAbsOnHit(double[] v, double[] hit) {
        double s = 0;
        int c = 0;
        for (int i = 0; i < Math.min(v.length, hit.length); i++) {
            if (hit[i] <= 0) continue;
            s += Math.abs(v[i]);
            c++;
        }
        return c == 0 ? 0 : s / c;
    }

    private static double sdOnHit(double[] v, double[] hit) {
        double s = 0, s2 = 0;
        int c = 0;
        for (int i = 0; i < Math.min(v.length, hit.length); i++) {
            if (hit[i] <= 0) continue;
            s += v[i];
            s2 += v[i] * v[i];
            c++;
        }
        if (c < 2) return 0;
        double m = s / c;
        return Math.sqrt(Math.max(0, s2 / c - m * m));
    }

    private static int targetSwitches(double[] err) {
        int sw = 0;
        boolean on = false;
        for (double e : err) {
            boolean now = Math.abs(e) < 0.15;
            if (!now && on) sw++;
            on = now;
        }
        return sw;
    }

    private static double settleTicks(double[] err) {
        double sum = 0;
        int cases = 0;
        for (int i = 1; i < err.length; i++) {
            if (Math.abs(err[i - 1]) <= 0.5) continue;
            for (int j = i; j < Math.min(err.length, i + 8); j++) {
                if (Math.abs(err[j]) < 0.1) { sum += j - i + 1; cases++; break; }
            }
        }
        return cases == 0 ? 8 : sum / cases;
    }

    private static double overshootRate(double[] err) {
        int over = 0, cross = 0;
        for (int i = 1; i < err.length; i++) {
            if (err[i] * err[i - 1] < 0 && Math.abs(err[i - 1]) > 0.1) {
                cross++;
                if (Math.abs(err[i]) > Math.abs(err[i - 1])) over++;
            }
        }
        return cross == 0 ? 0 : (double) over / cross;
    }

    private static double kurtosis(double[] v) {
        double m = mean(v), s2 = 0, s4 = 0;
        for (double x : v) {
            s2 += (x - m) * (x - m);
            s4 += Math.pow(x - m, 4);
        }
        double var = s2 / v.length;
        return var < 1e-12 ? 0 : (s4 / v.length) / (var * var);
    }

    private static double coupling(double[] y, double[] p) {
        int n = Math.min(y.length, p.length);
        if (n < 4) return 0;
        double my = 0, mp = 0;
        for (int i = 0; i < n; i++) { my += y[i]; mp += p[i]; }
        my /= n; mp /= n;
        double cov = 0, vy = 0, vp = 0;
        for (int i = 0; i < n; i++) {
            cov += (y[i] - my) * (p[i] - mp);
            vy += (y[i] - my) * (y[i] - my);
            vp += (p[i] - mp) * (p[i] - mp);
        }
        return (vy < 1e-12 || vp < 1e-12) ? 0 : cov / Math.sqrt(vy * vp);
    }

    private static double activityBalance(double[] v) {
        int w = 8;
        if (v.length < w * 2) return 0;
        double[] means = new double[v.length / w];
        for (int i = 0; i < means.length; i++) {
            double s = 0;
            for (int j = 0; j < w; j++) s += Math.abs(v[i * w + j]);
            means[i] = s / w;
        }
        double m = mean(means);
        return m < 1e-9 ? 0 : sd(means) / m;
    }
}
