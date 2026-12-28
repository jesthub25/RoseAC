package org.jestron.roseac.data;

import org.jestron.roseac.world.Box;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Baska bir oyuncunun bu istemcide gorunen konumu. Istemci yeni konuma 3 tikte kayar. Konumun hangi tikte islendigi
 * islem onaylariyla sinirlidir ama her zaman kesin degildir; istemcinin icinde olabilecegi butun durumlar (hangi hedefe,
 * kac adimi kaldi, nerede) ayri ayri izlenir. Sonuc ne gercekten dar ne gereksiz genistir.
 */
public final class Tracked {

    private static final double FAR = 16;
    private static final double TICK = 5.0E7;

    /** Olasi bir istemci durumu: goal numarali konuma steps adimi kalmis, kendisi bu kutunun icinde. */
    private static final class State {
        final int goal;
        final int steps;
        double x1, y1, z1, x2, y2, z2;

        State(int goal, int steps, double x1, double y1, double z1, double x2, double y2, double z2) {
            this.goal = goal;
            this.steps = steps;
            this.x1 = x1;
            this.y1 = y1;
            this.z1 = z1;
            this.x2 = x2;
            this.y2 = y2;
            this.z2 = z2;
        }
    }

    private double baseX;
    private double baseY;
    private double baseZ;
    private boolean known;
    /** x, y, z, gonderildigi islem, sira. Ilki istemcinin kesin isledigi en yeni konumdur. */
    private final ArrayDeque<double[]> goals = new ArrayDeque<>();
    private int next;
    private List<State> states = new ArrayList<>(4);
    private int lastAck;
    private long lastMove;

    /** Tek nokta tahmini: konumlarin hepsi kesinlestigi anda islenmis sayilir (nisan analizi icin). */
    private double seenX;
    private double seenY;
    private double seenZ;
    private int steps;
    private boolean seen;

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
        seen = false;
        goals.clear();
        states.clear();
    }

    private void queue(int sent) {
        if (goals.size() > 200) {
            goals.poll();
        }
        goals.add(new double[]{baseX, baseY, baseZ, sent, next++});
    }

    private double[] goal(int id) {
        for (double[] g : goals) {
            if (g[4] == id) {
                return g;
            }
        }
        return null;
    }

    /** Istemcinin su ana kadar islemis olabilecegi konumlar durumlara eklenir, kesin isledikleri eskileri siler. */
    private void deliver(int acked) {
        int sure = -1;
        for (double[] g : goals) {
            if (g[3] > acked) {
                break;
            }
            int id = (int) g[4];
            if (states.isEmpty()) {
                if (g[3] + 1 <= acked) {
                    states.add(new State(id, 0, g[0], g[1], g[2], g[0], g[1], g[2]));
                    sure = id;
                }
                continue;
            }
            for (int i = 0, n = states.size(); i < n; i++) {
                State s = states.get(i);
                if (s.goal < id) {
                    merge(states, new State(id, 3, s.x1, s.y1, s.z1, s.x2, s.y2, s.z2));
                }
            }
            if (g[3] + 1 <= acked) {
                sure = id;
            }
        }
        if (sure < 0) {
            return;
        }
        final int least = sure;
        states.removeIf(s -> s.goal < least);
        while (goals.peek()[4] < sure) {
            goals.poll();
        }
        double[] g = goals.peek();
        if (g[4] != applied) {
            applied = (int) g[4];
            steps = 3;
        }
    }

    private int applied = -1;

    private static void merge(List<State> into, State s) {
        for (State o : into) {
            if (o.goal == s.goal && o.steps == s.steps) {
                o.x1 = Math.min(o.x1, s.x1);
                o.y1 = Math.min(o.y1, s.y1);
                o.z1 = Math.min(o.z1, s.z1);
                o.x2 = Math.max(o.x2, s.x2);
                o.y2 = Math.max(o.y2, s.y2);
                o.z2 = Math.max(o.z2, s.z2);
                return;
            }
        }
        into.add(s);
    }

    /** Butun durumlar bir istemci tiki ilerler. */
    private List<State> slid(List<State> from) {
        List<State> out = new ArrayList<>(from.size() + 2);
        for (State s : from) {
            double[] g = s.steps == 0 ? null : goal(s.goal);
            if (g == null) {
                merge(out, new State(s.goal, 0, s.x1, s.y1, s.z1, s.x2, s.y2, s.z2));
                continue;
            }
            double k = 1.0 / s.steps;
            merge(out, new State(s.goal, s.steps - 1, s.x1 + (g[0] - s.x1) * k, s.y1 + (g[1] - s.y1) * k, s.z1 + (g[2] - s.z1) * k,
                    s.x2 + (g[0] - s.x2) * k, s.y2 + (g[1] - s.y2) * k, s.z2 + (g[2] - s.z2) * k));
        }
        return out;
    }

    /**
     * Istemci duruyorken tik basina paket gondermez: iki paket arasinda sessiz gecmis olabilecek tikler. Alt sinir kesin
     * gecen (onaylar ve sure birlikte), ust sinir en cok gecmis olabilecek tiktir.
     */
    private List<State> silent(List<State> from, int acked, long time) {
        double gap = lastMove == 0 ? 0 : (time - lastMove) / TICK;
        if (gap <= 1.5) {
            return from;
        }
        int least = Math.min(3, Math.max(0, (int) Math.min(acked - lastAck, gap) - 3)), most = Math.min(3, Math.max(least, (int) Math.ceil(gap)));
        List<State> now = from, all = new ArrayList<>(from.size() * 2);
        for (int k = 0; k <= most; k++) {
            if (k >= least) {
                for (State s : now) {
                    merge(all, new State(s.goal, s.steps, s.x1, s.y1, s.z1, s.x2, s.y2, s.z2));
                }
            }
            if (k < most) {
                now = slid(now);
            }
        }
        return all;
    }

    /**
     * Izleyen istemci bir tik isledi (hareket paketi geldi).
     *
     * @param x,z izleyenin konumu: cok uzaktaki oyuncunun ara konumlari hesaplanmaz (kalabalikta en buyuk tasarruf)
     */
    public void moved(int acked, long time, double x, double z) {
        deliver(acked);
        double[] g = goals.peek();
        if (states.isEmpty() || g == null) {
            lastAck = acked;
            lastMove = time;
            return;
        }
        if (Math.abs(g[0] - x) > FAR || Math.abs(g[2] - z) > FAR) {
            states.clear();
            states.add(new State((int) g[4], 0, g[0], g[1], g[2], g[0], g[1], g[2]));
            seen = false;
        } else {
            states = slid(silent(states, acked, time));
            follow(g);
        }
        lastAck = acked;
        lastMove = time;
    }

    private void follow(double[] g) {
        if (!seen || Math.abs(g[0] - seenX) > 8 || Math.abs(g[2] - seenZ) > 8) {
            seen = true;
            steps = 0;
            seenX = g[0];
            seenY = g[1];
            seenZ = g[2];
            return;
        }
        if (steps > 0) {
            seenX += (g[0] - seenX) / steps;
            seenY += (g[1] - seenY) / steps;
            seenZ += (g[2] - seenZ) / steps;
            steps--;
        }
    }

    /** @return bir sonraki hareketinden once (vurus aninda) hedefin ayak noktasinin olabilecegi kutu; bilinmiyorsa null */
    public Box possible(int acked, long time) {
        deliver(acked);
        if (states.isEmpty()) {
            return null;
        }
        Box b = null;
        for (State s : silent(states, acked, time)) {
            Box o = new Box(s.x1, s.y1, s.z1, s.x2, s.y2, s.z2);
            b = b == null ? o : b.union(o);
        }
        return b;
    }

    boolean shown() {
        return seen;
    }

    double shownX() {
        return seenX;
    }

    double shownY() {
        return seenY;
    }

    double shownZ() {
        return seenZ;
    }
}
