package org.jestron.roseac.fight;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Olen oyuncunun esyalarinin nereye dusecegi. Yalniz merkezden duz yolla varilabilen, altinda zemin olan yerler secilir:
 * duvarin arkasi, ucurum, lav ve kaktus secilmez. Esya oraya isinlanmaz, itilir; duvari oyunun kendi carpismasi durdurur.
 */
final class Scatter {

    interface Floor {
        /** Bu sutunda esyanin duracagi yukseklik; duvar, tehlike ya da bosluksa NaN. */
        double top(int x, int z);
    }

    /** Oyunun esyaya verdigi yukari hiz. */
    static final double UP = 0.2;
    /** Yarim esya genisligi ve biraz pay: duvara ve kenara bu kadar yaklasilir. */
    private static final double SIDE = 0.2;
    private static final int TRIES = 16;

    final double x;
    final double y;
    final double z;
    private final double radius;
    private final Floor floor;
    private final Random random;
    private final Map<Long, Double> known = new HashMap<>();

    Scatter(double x, double y, double z, double radius, Floor floor, Random random) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
        this.floor = floor;
        this.random = random;
    }

    private double top(double px, double pz) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        return known.computeIfAbsent((long) bx << 32 | bz & 0xffffffffL, k -> floor.top(bx, bz));
    }

    private boolean open(double px, double pz) {
        return !Double.isNaN(top(px, pz));
    }

    private boolean clear(double px, double pz) {
        return open(px - SIDE, pz - SIDE) && open(px + SIDE, pz - SIDE) && open(px - SIDE, pz + SIDE) && open(px + SIDE, pz + SIDE);
    }

    /** @return {x, z, zemin}; uygun yer yoksa null: esya oldugu yere duser */
    double[] target() {
        for (int i = 0; i < TRIES; i++) {
            double far = radius * Math.sqrt(random.nextDouble()), angle = random.nextDouble() * Math.PI * 2;
            double dx = Math.cos(angle) * far, dz = Math.sin(angle) * far;
            if (reaches(dx, dz, far)) {
                return new double[]{x + dx, z + dz, top(x + dx, z + dz)};
            }
        }
        return null;
    }

    private boolean reaches(double dx, double dz, double far) {
        int n = (int) Math.ceil(far / 0.25);
        // Duvara yaslanmis oyuncunun kendi yeri dar olabilir; ilk adim yalniz ortasindan sorulur
        for (int i = 1; i <= n; i++) {
            double t = (double) i / n, px = x + dx * t, pz = z + dz * t;
            if (i < n && far * t < 0.3 ? !open(px, pz) : !clear(px, pz)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Yatay hizi 1 olan esyanin durana kadar gidecegi yol; oyunun esya hareketiyle ayni.
     *
     * @param height zeminden yukseklik
     * @param slide  zeminin kayganligi (tas 0.6, buz 0.98)
     */
    static double travel(double height, double slide) {
        double h = Math.max(0, height), up = UP, speed = 1, sum = 0;
        boolean ground = false;
        for (int i = 0; i < 400 && speed > 0.003; i++) {
            up -= 0.04;
            sum += speed;
            h += up;
            if (h <= 0) {
                h = 0;
                up = 0;
                ground = true;
            }
            speed *= ground ? slide * 0.98 : 0.98;
            up *= 0.98;
        }
        return sum;
    }
}
