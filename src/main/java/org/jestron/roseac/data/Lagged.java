package org.jestron.roseac.data;

/**
 * Sunucuda degisen ama istemcinin ne zaman ogrendigi kesin olmayan bir deger. Eski deger, istemci degisikligi
 * kesin gordukten birkac tik sonrasina kadar olasi sayilir.
 */
public final class Lagged {

    private static final int SIZE = 8;
    private final double[] values = new double[SIZE];
    private final int[] until = new int[SIZE];
    private int count;
    private double current;
    private boolean set;

    public Lagged(double initial) {
        current = initial;
    }

    /** @param sent su ana kadar gonderilen son islem sirasi */
    public void set(double v, int sent) {
        if (set && v == current) {
            return;
        }
        if (set) {
            if (count == SIZE) {
                System.arraycopy(values, 1, values, 0, SIZE - 1);
                System.arraycopy(until, 1, until, 0, SIZE - 1);
                count--;
            }
            values[count] = current;
            until[count++] = sent + 4;
        }
        current = v;
        set = true;
    }

    public void prune(int acked) {
        int drop = 0;
        while (drop < count && until[drop] <= acked) {
            drop++;
        }
        if (drop > 0) {
            System.arraycopy(values, drop, values, 0, count - drop);
            System.arraycopy(until, drop, until, 0, count - drop);
            count -= drop;
        }
    }

    public double now() {
        return current;
    }

    public double max() {
        double m = current;
        for (int i = 0; i < count; i++) {
            m = Math.max(m, values[i]);
        }
        return m;
    }

    public double min() {
        double m = current;
        for (int i = 0; i < count; i++) {
            m = Math.min(m, values[i]);
        }
        return m;
    }

    public boolean steady() {
        return count == 0;
    }

    public int size() {
        return count + 1;
    }

    /** 0 = guncel, sonrakiler eski degerler. */
    public double get(int i) {
        return i == 0 ? current : values[count - i];
    }
}
