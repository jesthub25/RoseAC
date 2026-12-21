package org.jestron.roseac;

/** Sunucu sagligi: TPS, takilmalar ve eklentinin kendi yuku. */
public final class Health {

    private final long[] ticks = new long[100];
    private int count;
    private long last;
    private long spikeUntil;
    private volatile double tps = 20;
    private volatile double load;
    private volatile boolean lagging;
    private final double minTps;

    public Health(double minTps) {
        this.minTps = minTps;
    }

    void tick() {
        long now = System.nanoTime();
        if (last != 0 && now - last > 400_000_000L) {
            // Sunucu takildi: istemcilerin hareketleri kisa sure guvenilir olcu degildir.
            spikeUntil = now + 1_500_000_000L;
        }
        last = now;
        int i = count++ % ticks.length;
        long old = ticks[i];
        ticks[i] = now;
        if (old != 0) {
            tps = Math.min(20, ticks.length * 1.0E9 / (now - old));
        }
        lagging = now < spikeUntil || tps < minTps;
    }

    void spent(long nanos) {
        load = load * 0.98 + nanos / 1.0E6 * 0.02;
    }

    public double tps() {
        return tps;
    }

    /** Tik basina harcanan ortalama sure (ms). */
    public double load() {
        return load;
    }

    public boolean lagging() {
        return lagging;
    }
}
