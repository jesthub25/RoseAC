package org.jestron.roseac.data;

import org.jestron.roseac.world.Box;
import org.junit.Test;

import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Savas kontrollerinin temeli: gercekci insan hicbir zaman isaretlenmez, hedefi dogrudan okuyan hile isaretlenir. */
public class AimTest {

    /** Oyuncu sayisi kadar dovus; kacinda karar cikti. */
    private static int caught(Duelist.Hand hand, int players, int ticks, double alone, double together) {
        int caught = 0;
        for (int s = 0; s < players; s++) {
            AimTrack t = new AimTrack();
            double[] last = new double[2], shares = new double[6], proofs = new double[6];
            int[] n = {0, 0};
            new Duelist(s * 7919L + hand.ordinal() * 1000003L + 5, hand).run(ticks, (tick, x, y, z, yaw, pitch, target, acked, attack) -> {
                target.moved(acked, tick * 50_000_000L, x, z);
                if (target.shown() && tick > 0) {
                    t.feed(last[0], last[1], target.shownX(), target.shownZ(), yaw);
                    if (t.full() && t.measure()) {
                        shares[n[0] % 6] = t.early;
                        proofs[n[0] % 6] = t.sure;
                        n[0]++;
                        n[1] += Combat.verdict(shares, proofs, n[0], alone, together) > 0 ? 1 : 0;
                    }
                }
                last[0] = x;
                last[1] = z;
            });
            caught += n[1] > 0 ? 1 : 0;
        }
        return caught;
    }

    private static final int SCALE = Integer.getInteger("olcek", 1);

    /** En siki duzeyin (zor) sinirlariyla: normal, kusursuz ve rakibin ritmini ezberlemis insan. */
    @Test
    public void humansAreNeverFlagged() {
        for (Duelist.Hand h : new Duelist.Hand[]{Duelist.Hand.INSAN, Duelist.Hand.KUSURSUZ_INSAN, Duelist.Hand.RITIM_TUTAN, Duelist.Hand.ANI_DONEN}) {
            assertEquals(h.name(), 0, caught(h, 60 * SCALE, 8000, 10, 7));
        }
    }

    /** En gevsek duzeyin (basit) sinirlariyla. */
    @Test
    public void aimCheatsAreFlagged() {
        assertEquals(20, caught(Duelist.Hand.KILLAURA, 20, 2000, 15, 10));
        assertEquals(20, caught(Duelist.Hand.KILLAURA_YUMUSAK, 20, 2000, 15, 10));
        int assist = caught(Duelist.Hand.ASSIST, 40, 6000, 12, 8), noisy = caught(Duelist.Hand.KILLAURA_GURULTULU, 40, 8000, 12, 8);
        assertTrue("assist " + assist, assist >= 38);
        assertTrue("gurultulu " + noisy, noisy >= 34);
    }

    /** Istemcinin ekraninda gordugu hedef her zaman hesaplanan kutunun icinde: Reach ve Hitbox buna dayanir. */
    @Test
    public void targetIsAlwaysInsideTheComputedBox() {
        long[] n = new long[2];
        double[] size = new double[2];
        for (int s = 0; s < 60 * SCALE; s++) {
            Duelist d = new Duelist(s * 104729L + 3, Duelist.Hand.INSAN);
            d.splitAcks = s % 3 * 0.15;
            d.run(4000, (tick, x, y, z, yaw, pitch, target, acked, attack) -> {
                // Vurus paketi bu tikin hareketinden once gelir
                Box b = target.possible(acked, tick * 50_000_000L);
                target.moved(acked, tick * 50_000_000L, x, z);
                if (b != null && tick > 60) {
                    n[0]++;
                    size[0] += Math.max(b.x2 - b.x1, b.z2 - b.z1);
                    size[1] = Math.max(size[1], Math.max(b.x2 - b.x1, b.z2 - b.z1));
                    if (!b.grow(1.0E-6, 1.0E-6).contains(d.shown[0], d.shown[1], d.shown[2])) {
                        n[1]++;
                        System.out.printf(Locale.ROOT, "disarida: tik %d kutu (%.3f..%.3f %.3f..%.3f %.3f..%.3f) gercek (%.3f %.3f %.3f) uzaklik %.1f%n", tick, b.x1, b.x2, b.y1, b.y2, b.z1, b.z2,
                                d.shown[0], d.shown[1], d.shown[2], Math.hypot(d.shown[0] - x, d.shown[2] - z));
                    }
                }
            });
        }
        assertEquals(String.format(Locale.ROOT, "%d tikte kutu disi", n[0]), 0, n[1]);
        System.out.printf(Locale.ROOT, "kutu ortalama %.3f en genis %.3f%n", size[0] / n[0], size[1]);
        assertTrue("kutu gereksiz genis: " + size[0] / n[0], size[0] / n[0] < 0.4);
    }
}
