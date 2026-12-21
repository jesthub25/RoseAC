package org.jestron.roseac.data;

import org.jestron.roseac.world.Box;

import java.util.ArrayDeque;

/**
 * Baska bir oyuncunun bu istemcide gorunen konumu. Istemci yeni konuma 3 tikte kayar; paketlerin hangi tikte
 * uygulandigi islem onaylariyla sinirlanir. Sonuc hedefin olabilecegi butun noktalari kapsar.
 */
public final class Tracked {

    private static final double FAR = 16;

    private double baseX;
    private double baseY;
    private double baseZ;
    private boolean known;
    private boolean applied;
    private Box start;
    private double tx;
    private double ty;
    private double tz;
    private int appliedTick;
    private int appliedAck;
    private long appliedTime;
    /** x, y, z, ilk olasi islem */
    private final ArrayDeque<double[]> pending = new ArrayDeque<>();

    public void absolute(double x, double y, double z, int sent) {
        baseX = x;
        baseY = y;
        baseZ = z;
        known = true;
        queue(sent);
    }

    public void relative(double x, double y, double z, int sent) {
        if (!known) {
            return;
        }
        baseX += x;
        baseY += y;
        baseZ += z;
        queue(sent);
    }

    public void lose() {
        known = false;
        applied = false;
        pending.clear();
    }

    private void queue(int sent) {
        if (pending.size() > 200) {
            pending.poll();
        }
        pending.add(new double[]{baseX, baseY, baseZ, sent});
    }

    /**
     * Istemcinin kesin aldigi konumlari uygular.
     *
     * @param clientTick gorulen hareket paketi sayisi
     * @param time       islenen paketin varis ani
     */
    public void advance(int acked, int clientTick, long time) {
        advance(acked, clientTick, time, tx, tz);
    }

    /** @param x,z izleyenin konumu: cok uzaktaki oyuncunun ara konumlari hesaplanmaz (kalabalikta en buyuk tasarruf) */
    public void advance(int acked, int clientTick, long time, double x, double z) {
        while (!pending.isEmpty() && pending.peek()[3] + 1 <= acked) {
            double[] p = pending.poll();
            if (Math.abs(p[0] - x) > FAR || Math.abs(p[2] - z) > FAR) {
                start = null;
            } else {
                start = applied ? hull(acked, clientTick, time) : point(p[0], p[1], p[2]);
            }
            tx = p[0];
            ty = p[1];
            tz = p[2];
            appliedTick = clientTick;
            appliedAck = acked;
            appliedTime = time;
            applied = true;
        }
    }

    private static Box point(double x, double y, double z) {
        return new Box(x, y, z, x, y, z);
    }

    private Box lerp(double t) {
        if (start == null) {
            start = point(tx, ty, tz);
        }
        return new Box(start.x1 + (tx - start.x1) * t, start.y1 + (ty - start.y1) * t, start.z1 + (tz - start.z1) * t,
                start.x2 + (tx - start.x2) * t, start.y2 + (ty - start.y2) * t, start.z2 + (tz - start.z2) * t);
    }

    /**
     * Istemci duruyorken tik basina paket gondermez; gecen tik sayisi bu durumda onaylardan ve sureden kestirilir.
     * Alt sinir temkinli (en az), ust sinir en cok gecmis olabilecek tiktir.
     */
    private Box hull(int acked, int clientTick, long time) {
        int moves = clientTick - appliedTick;
        double elapsed = (time - appliedTime) / 5.0E7;
        int low = Math.max(moves - 1, (int) Math.min(acked - appliedAck, elapsed) - 2);
        int high = Math.max(moves + 1, (int) Math.ceil(elapsed) + 1);
        low = Math.min(3, Math.max(0, low));
        high = Math.min(3, Math.max(low, high));
        Box b = lerp(low / 3.0);
        return high > low ? b.union(lerp(high / 3.0)) : b;
    }

    /** @return hedefin ayak noktasinin olabilecegi kutu; bilinmiyorsa null */
    public Box possible(int acked, int clientTick, long time) {
        if (!applied) {
            return null;
        }
        Box b = hull(acked, clientTick, time);
        for (double[] p : pending) {
            if (p[3] > acked) {
                break;
            }
            b = b.union(point(p[0], p[1], p[2]));
        }
        return b;
    }

    /** En guncel tek nokta tahmini (nisan analizi icin). */
    public double[] centre(int clientTick) {
        if (!applied) {
            return null;
        }
        Box b = lerp(Math.min(3, Math.max(0, clientTick - appliedTick)) / 3.0);
        return new double[]{(b.x1 + b.x2) / 2, b.y1, (b.z1 + b.z2) / 2};
    }
}
