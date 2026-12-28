package org.jestron.roseac.data;

import org.jestron.roseac.data.RocketSwap.Way;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Paket siralari gercek istemcininkiyle aynidir: yuva, (ek hareket), kullanma, hareket, (tik sonu). */
public class RocketSwapTest {

    private static final long MS = 1_000_000L;
    private final List<RocketSwap.Hit> hits = new ArrayList<>();
    private long now = 5_000 * MS;

    private RocketSwap of(int protocol) {
        RocketSwap r = new RocketSwap(hits::add);
        r.client(protocol, false);
        tick(r, protocol, 50);
        return r;
    }

    private void tick(RocketSwap r, int protocol, double ms) {
        r.move(false);
        if (protocol >= 768) {
            r.tickEnd();
        }
        now += (long) (ms * MS);
    }

    private long at(double ms) {
        return now += (long) (ms * MS);
    }

    @Test
    public void silentSlotIsCaughtOnEveryClient() {
        for (int protocol : new int[]{736, 754, 758, 763, 767, 774}) {
            hits.clear();
            RocketSwap r = of(protocol);
            r.swap(Way.SLOT, at(0));
            r.use(false, at(0.1));
            r.swap(Way.SLOT, at(0.1));
            assertTrue("fisek oldugu daha bilinmiyor", hits.isEmpty());
            r.rocket(false, at(3));
            assertEquals(1, hits.size());
            assertTrue(hits.get(0).same);
            assertFalse(hits.get(0).offHand);
        }
    }

    @Test
    public void clickSlotAndOffHand() {
        for (Way way : new Way[]{Way.CLICK, Way.HANDS}) {
            for (boolean off : new boolean[]{false, true}) {
                hits.clear();
                RocketSwap r = of(758);
                r.swap(way, at(0));
                r.move(true);
                r.use(off, at(0.1));
                long used = now;
                r.rocket(off, used + 1);
                r.swap(way, at(0.1));
                assertEquals(1, hits.size());
                assertTrue(hits.get(0).same);
                assertEquals(off, hits.get(0).offHand);
                assertEquals(way, hits.get(0).way);
            }
        }
    }

    @Test
    public void onlyRocketsOfThatHandCount() {
        RocketSwap r = of(758);
        r.swap(Way.SLOT, at(0));
        r.use(false, at(0.1));
        r.swap(Way.SLOT, at(0.1));
        r.rocket(true, at(5));
        assertTrue(hits.isEmpty());
        r.rocket(false, at(3000));
        assertTrue("cok sonra gelen fisek eski kullanimi dogrulamaz", hits.isEmpty());
    }

    /** Fisek yigini bitince yenisini ayni tikte cantadan ceken yardimci modlar. */
    @Test
    public void refillIsNotHidden() {
        RocketSwap r = of(758);
        r.swap(Way.SLOT, at(0));
        tick(r, 758, 50);
        tick(r, 758, 50);
        r.use(false, at(0.1));
        r.rocket(false, at(1));
        r.swap(Way.CLICK, at(0.1));
        assertTrue(hits.isEmpty());
    }

    /** Tiklar arasi duran istemci hareket yollamaz: ayni tik sanilmamali. */
    @Test
    public void silentTicksAreNotOneTick() {
        RocketSwap r = of(758);
        r.swap(Way.SLOT, at(0));
        r.use(false, at(60));
        r.rocket(false, at(1));
        r.swap(Way.SLOT, at(55));
        assertTrue(hits.isEmpty());
        // Birikip birlikte gelen paketler: arada istemcinin olcum cevabi vardir
        tick(r, 758, 50);
        r.swap(Way.SLOT, at(0));
        tick(r, 758, 0);
        tick(r, 758, 0);
        r.use(false, at(0));
        r.rocket(false, at(1));
        r.answered();
        r.swap(Way.SLOT, at(1));
        assertTrue(hits.isEmpty());
    }

    /** Insan: yuva, sag tik, geri. Baglanti takilip paketleri toplu getirse de ayni tik sayilmaz. */
    @Test
    public void humansNeverLookHidden() {
        Random rnd = new Random(7);
        for (int protocol : new int[]{736, 754, 758, 763, 767, 774}) {
            RocketSwap r = of(protocol);
            for (int i = 0; i < 200_000; i++) {
                boolean burst = rnd.nextInt(3) == 0;
                double step = burst ? 0.02 : 50;
                boolean off = rnd.nextInt(4) == 0;
                if (!off || rnd.nextBoolean()) {
                    r.swap(Way.SLOT, at(0));
                }
                for (int k = rnd.nextInt(3); k > 0; k--) {
                    tick(r, protocol, step);
                }
                if (off) {
                    r.use(false, at(0));
                }
                if (protocol >= 755 && protocol <= 766) {
                    r.move(true);
                }
                r.use(off, at(0));
                if (rnd.nextBoolean()) {
                    r.rocket(off, now + 1);
                }
                for (int k = 1 + rnd.nextInt(5); k > 0; k--) {
                    tick(r, protocol, step);
                }
                r.swap(rnd.nextInt(5) == 0 ? Way.HANDS : Way.SLOT, at(0));
                r.rocket(off, now + 1);
                for (int k = 1 + rnd.nextInt(8); k > 0; k--) {
                    tick(r, protocol, step);
                }
            }
        }
        for (RocketSwap.Hit h : hits) {
            assertFalse(h.same);
        }
    }

    @Test
    public void oneTickRoundTripIsOnlyQuick() {
        RocketSwap r = of(774);
        r.swap(Way.SLOT, at(0));
        r.use(false, at(0));
        r.rocket(false, at(1));
        tick(r, 774, 50);
        r.swap(Way.SLOT, at(0));
        assertEquals(1, hits.size());
        assertFalse(hits.get(0).same);
        hits.clear();
        r.swap(Way.SLOT, at(500));
        tick(r, 774, 50);
        r.use(false, at(0));
        r.rocket(false, at(1));
        tick(r, 774, 50);
        r.swap(Way.SLOT, at(0));
        assertTrue("iki tik: hizli insan", hits.isEmpty());
    }
}
