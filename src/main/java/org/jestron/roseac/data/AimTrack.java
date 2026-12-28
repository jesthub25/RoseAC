package org.jestron.roseac.data;

import java.util.Arrays;

/**
 * Nisanin hedefe tepkisi. Insan gozuyle gorup eliyle duzeltir: hedefin beklenmedik yon degisimine en erken 2-3 tikte uyar.
 * Killaura ve aim assist hedefin konumunu dogrudan okur, ayni ya da bir sonraki tikte uyar. Oyuncunun kendi hareketi
 * (onceden bilinir) hesaba katilmaz, yalnizca hedefin acisal ivmesi ile farenin ivmesi karsilastirilir.
 */
final class AimTrack {

    /** Bir karar icin gereken ornek (hareket paketi) sayisi. */
    static final int SIZE = 400;
    static final int LAGS = 8;
    private static final int N = LAGS + 1;

    /** En kucuk kareler toplamlari: tepki(t) = toplam b(k) * hedefin ivmesi(t - k). */
    private final double[][] xx = new double[N][N];
    private final double[] xy = new double[N];
    private double yy;
    private int count;
    private int moved;
    private final double[] cause = new double[N];

    private boolean known;
    private double sx, sz, tx, tz;
    private float yaw;
    private double lastTurn, lastPull, lastOwn;
    private int fed;

    /** Son olcum: ilk iki tikteki tepki payi (0 = insan, 1 = kilitli), bunun olcum hatasina orani, 3-6. tik payi. */
    double early;
    double sure;
    double human;

    void reset() {
        cut();
        clear();
    }

    private void clear() {
        for (double[] r : xx) {
            Arrays.fill(r, 0);
        }
        Arrays.fill(xy, 0);
        yy = 0;
        count = 0;
        moved = 0;
    }

    /** Zincir koptu (isinlanma, hedef degisti): toplanan ornekler kalir, kopukluk uzerinden fark alinmaz. */
    void cut() {
        known = false;
        fed = 0;
    }

    /**
     * Her hareket paketinde: oyuncunun paketten ONCEKI yeri, hedefin o tikte istemcide gorunen yeri ve paketin bakisi.
     */
    void feed(double x, double z, double targetX, double targetZ, float newYaw) {
        double gx = targetX - x, gz = targetZ - z, far = gx * gx + gz * gz;
        if (far < 1.7 || far > 64) {
            // Ic ice gecerken aci her yone firlar, uzakta ise olculemeyecek kadar kucuktur
            cut();
            return;
        }
        if (known) {
            double before = angle(sx, sz, tx, tz);
            double pull = wrap(angle(x, z, targetX, targetZ) - angle(x, z, tx, tz)), own = wrap(angle(x, z, tx, tz) - before);
            double turn = newYaw - yaw - own;
            boolean broken = Math.abs(turn) > 60 || Math.abs(pull) > 40;
            if (broken) {
                fed = 0;
            } else {
                System.arraycopy(cause, 0, cause, 1, N - 1);
                cause[0] = clip(pull - lastPull);
                if (++fed > N + 1) {
                    add(clip(turn - lastTurn));
                }
            }
            lastTurn = turn;
            lastPull = pull;
        }
        known = true;
        sx = x;
        sz = z;
        tx = targetX;
        tz = targetZ;
        yaw = newYaw;
    }

    private void add(double e) {
        for (int i = 0; i < N; i++) {
            for (int k = 0; k <= i; k++) {
                xx[i][k] += cause[i] * cause[k];
            }
            xy[i] += cause[i] * e;
        }
        yy += e * e;
        count++;
        if (Math.abs(cause[0]) > 0.8) {
            moved++;
        }
    }

    boolean full() {
        return count >= SIZE;
    }

    /** Pencereyi degerlendirir ve bosaltir: her karar bagimsiz orneklerden cikar. */
    boolean measure() {
        boolean enough = moved >= SIZE / 8 && solve();
        clear();
        return enough;
    }

    private boolean solve() {
        // Cholesky: xx = L * L'
        double[][] l = new double[N][N];
        for (int i = 0; i < N; i++) {
            for (int k = 0; k <= i; k++) {
                double v = xx[i][k] + (i == k ? 1.0E-3 * xx[i][i] + 1.0E-6 : 0);
                for (int q = 0; q < k; q++) {
                    v -= l[i][q] * l[k][q];
                }
                if (i == k) {
                    if (v <= 0) {
                        return false;
                    }
                    l[i][i] = Math.sqrt(v);
                } else {
                    l[i][k] = v / l[k][k];
                }
            }
        }
        double[] b = back(l, xy), first = new double[N];
        double rest = yy;
        for (int i = 0; i < N; i++) {
            rest -= b[i] * xy[i];
        }
        first[0] = 1;
        first[1] = 1;
        double[] w = back(l, first);
        double error = Math.sqrt(Math.max(1.0E-9, rest) / (count - N) * (w[0] + w[1]));
        early = b[0] + b[1];
        sure = early / error;
        human = b[2] + b[3] + b[4] + b[5];
        return true;
    }

    private static double[] back(double[][] l, double[] y) {
        double[] v = y.clone();
        for (int i = 0; i < N; i++) {
            for (int k = 0; k < i; k++) {
                v[i] -= l[i][k] * v[k];
            }
            v[i] /= l[i][i];
        }
        for (int i = N - 1; i >= 0; i--) {
            for (int k = i + 1; k < N; k++) {
                v[i] -= l[k][i] * v[k];
            }
            v[i] /= l[i][i];
        }
        return v;
    }

    private static double clip(double v) {
        return Math.max(-12, Math.min(12, v));
    }

    static double angle(double x, double z, double tx, double tz) {
        return Math.toDegrees(Math.atan2(-(tx - x), tz - z));
    }

    static double wrap(double a) {
        a %= 360;
        return a > 180 ? a - 360 : a < -180 ? a + 360 : a;
    }
}
