package org.jestron.roseac.fight;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ScatterTest {

    private static Scatter scatter(double x, double z, double radius, Scatter.Floor f) {
        return new Scatter(x, 64, z, radius, f, new Random(5));
    }

    @Test
    public void staysInsideRadius() {
        Scatter s = scatter(0.5, 0.5, 2, (x, z) -> 64);
        double far = 0;
        for (int i = 0; i < 2000; i++) {
            double[] t = s.target();
            far = Math.max(far, Math.hypot(t[0] - 0.5, t[1] - 0.5));
        }
        assertTrue("en uzak " + far, far <= 2 && far > 1.9);
    }

    /** Oyuncu duvara yaslanmis: x >= 1 duvar, arkasi bos. */
    @Test
    public void neverBehindWall() {
        Scatter s = scatter(0.7, 0.5, 4, (x, z) -> x == 1 ? Double.NaN : 64);
        for (int i = 0; i < 2000; i++) {
            double[] t = s.target();
            assertTrue(t == null || t[0] <= 0.8);
        }
        assertNotNull(s.target());
    }

    /** Uc bloklu platformun kenari; disi bosluk. */
    @Test
    public void neverOverTheEdge() {
        Scatter s = scatter(1.3, 0.5, 5, (x, z) -> x >= -1 && x <= 1 && z >= -1 && z <= 1 ? 64 : Double.NaN);
        for (int i = 0; i < 2000; i++) {
            double[] t = s.target();
            assertTrue(t == null || t[0] > -0.9 && t[0] < 1.9 && t[1] > -0.9 && t[1] < 1.9);
        }
    }

    @Test
    public void nowhereToGo() {
        assertNull(scatter(0.5, 0.5, 3, (x, z) -> Double.NaN).target());
        // Bir blokluk kuyu: yalniz kendi blogunun ici
        Scatter s = scatter(0.5, 0.5, 2, (x, z) -> x == 0 && z == 0 ? 64 : Double.NaN);
        for (int i = 0; i < 500; i++) {
            double[] t = s.target();
            assertTrue(t == null || Math.abs(t[0] - 0.5) <= 0.3 && Math.abs(t[1] - 0.5) <= 0.3);
        }
    }

    /** Oyunun esya hareketi elle yurutulur: itilen esya hedefinde durur. */
    @Test
    public void landsOnTarget() {
        for (double height : new double[]{0, 1.32, 4}) {
            for (double slide : new double[]{0.6, 0.98}) {
                double want = 1.7, v = want / Scatter.travel(height, slide), x = 0, y = height, up = 0.2;
                for (int i = 0; i < 600; i++) {
                    up -= 0.04;
                    x += v;
                    y += up;
                    boolean ground = y <= 0;
                    if (ground) {
                        y = 0;
                        up = 0;
                    }
                    v *= ground ? slide * 0.98 : 0.98;
                    up *= 0.98;
                }
                assertEquals(want, x, 0.05);
            }
        }
    }
}
