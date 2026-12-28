package org.jestron.roseac.physics;

/** Oyuncunun tikler arasi tasinan fizik durumu: konum ve olasi hizlar. */
public final class MoveState {

    static final int MAX = 64;

    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public float lastYaw;
    public float lastPitch;
    /** Bir onceki tik kesin yerde bitti. */
    public boolean ground = true;
    /** Bir onceki tik yerde bitmis olabilir. */
    public boolean groundMaybe = true;

    /** Eski istemcide gizli hareketten sonra kalan bir tiklik belirsizlik. */
    double carry;
    /** Konumu gonderilmemis (esigin altinda kalan) dikey yol. */
    double pend;
    int carryTicks;

    final double[] vx = new double[MAX];
    final double[] vy = new double[MAX];
    final double[] vz = new double[MAX];
    int count;

    public MoveState() {
        resetVelocity();
    }

    /** Sunucu isinlamasi: konum kesin, hiz ya sifirlanmis ya da korunmustur. */
    public void teleport(double nx, double ny, double nz) {
        x = nx;
        y = ny;
        z = nz;
        int n = Math.min(count, MAX - 4);
        double[] ox = new double[n], oy = new double[n], oz = new double[n];
        System.arraycopy(vx, 0, ox, 0, n);
        System.arraycopy(vy, 0, oy, 0, n);
        System.arraycopy(vz, 0, oz, 0, n);
        count = 0;
        add(0, 0, 0);
        add(0, -0.0784, 0);
        for (int i = 0; i < n; i++) {
            add(ox[i], oy[i], oz[i]);
        }
        ground = false;
        groundMaybe = true;
        carry = 0;
        pend = 0;
    }

    /** Kontrol edilmeyen bir hareketi izler: hiz gercek yer degistirmeden alinir. */
    public void follow(double nx, double ny, double nz) {
        double dx = nx - x, dy = ny - y, dz = nz - z;
        x = nx;
        y = ny;
        z = nz;
        count = 0;
        add(dx * 0.91, (dy - 0.08) * 0.98, dz * 0.91);
        add(dx * 0.546, -0.0784000015258789, dz * 0.546);
        add(dx, dy, dz);
        add(0, 0, 0);
        ground = false;
        groundMaybe = true;
        carry = 0;
        pend = 0;
    }

    public void resetVelocity() {
        count = 0;
        add(0, -0.0784000015258789, 0);
        add(0, 0, 0);
        groundMaybe = true;
    }

    public void add(double x, double y, double z) {
        for (int i = 0; i < count; i++) {
            if (Math.abs(vx[i] - x) < 1.0E-4 && Math.abs(vy[i] - y) < 1.0E-4 && Math.abs(vz[i] - z) < 1.0E-4) {
                return;
            }
        }
        if (count < MAX) {
            vx[count] = x;
            vy[count] = y;
            vz[count] = z;
            count++;
        }
    }

    public int candidates() {
        return count;
    }

    public double speed() {
        double best = 0;
        for (int i = 0; i < count; i++) {
            best = Math.max(best, Math.sqrt(vx[i] * vx[i] + vz[i] * vz[i]));
        }
        return best;
    }

    public double firstY() {
        return count == 0 ? 0 : vy[0];
    }
}
