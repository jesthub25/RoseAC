package org.jestron.roseac.data;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.function.Consumer;

/**
 * Gizli fisek (ElytraTarget): elinde kilic gorunurken fisegi bir anligina ele alip kullanan ve geri birakan hile.
 *
 * Oyunun kendisi bir istemci tikinde once yuva tuslarini, sonra sag tiki isler ve tiki hareket paketiyle bitirir; yuva
 * degisikligi en erken sonraki tikte gider. Kullanma paketinden sonra ayni tik icinde gelen yuva, envanter tiklamasi ya da
 * el degistirme paketi bu yuzden elle uretilemez. Olcu sure degil paket sirasidir: gecikme ve hizli parmak sirayi bozmaz.
 */
final class RocketSwap {

    enum Way {
        SLOT("yuva paketi"), CLICK("envanter tiklamasi"), HANDS("el degistirme");

        final String text;

        Way(String text) {
            this.text = text;
        }
    }

    static final class Hit {
        final boolean offHand;
        final Way way;
        /** Kullanma ile geri alma arasi. */
        final double ms;
        /** Ayni tikte geri alindi; degilse yalnizca insan disi hizli. */
        final boolean same;
        private final long used;

        Hit(boolean offHand, Way way, double ms, boolean same, long used) {
            this.offHand = offHand;
            this.way = way;
            this.ms = ms;
            this.same = same;
            this.used = used;
        }
    }

    private static final class Use {
        final long time;
        final int tick;
        /** Kullanmadan onceki son el ya da yuva degisikligi: fisek o anda ele alinmis olabilir. */
        final int inTick;
        final long inTime;
        boolean open = true;
        boolean waited;
        boolean done;

        Use(long time, int tick, int inTick, long inTime) {
            this.time = time;
            this.tick = tick;
            this.inTick = inTick;
            this.inTime = inTime;
        }
    }

    /** Tik sonu paketi olmayan istemcide ayni tik sayilacak en uzun sure: hareketsiz istemci tikini bildirmez. */
    private static final double SAME_MS = 30;
    /** Ele alma, kullanma ve geri birakmanin tamami. */
    private static final double QUICK_MS = 110;
    private static final long KEEP = 1_000_000_000L;

    private final Consumer<Hit> found;
    private final Use[] uses = new Use[2];
    private final ArrayDeque<Hit> pending = new ArrayDeque<>();
    /** Sunucunun suzulurken fisek kullanimini isledigi son an, ele gore; 0 = hic. */
    private final long[] fired = new long[2];

    /** 1.21.2+ istemci her tikin sonunu ayrica bildirir. */
    private boolean ends;
    private boolean canEnd;
    private int tick;
    private int swapTick = -100;
    private long swapTime;

    RocketSwap(Consumer<Hit> found) {
        this.found = found;
    }

    /** @param hidden istemcinin gercek surumu bilinmiyor */
    void client(int protocol, boolean hidden) {
        canEnd = protocol >= 768 && !hidden;
        ends &= canEnd;
    }

    /** @param extra 1.17+ istemcinin sag tikla birlikte yolladigi, konumu ayni ek paket: tik degildir */
    void move(boolean extra) {
        if (!ends && !extra) {
            nextTick();
        }
    }

    void tickEnd() {
        if (canEnd) {
            ends = true;
            nextTick();
        }
    }

    private void nextTick() {
        tick++;
        for (Use u : uses) {
            if (u != null) {
                u.open = false;
            }
        }
    }

    /** Istemci olcum paketini cevapladi: bu, tiklerin arasinda olur. */
    void answered() {
        for (Use u : uses) {
            if (u != null) {
                u.waited = true;
            }
        }
    }

    void use(boolean offHand, long time) {
        uses[offHand ? 1 : 0] = new Use(time, tick, swapTick, swapTime);
    }

    void swap(Way way, long time) {
        for (int i = 0; i < 2; i++) {
            Use u = uses[i];
            if (u == null || u.done) {
                continue;
            }
            double ms = (time - u.time) / 1.0E6;
            boolean same = u.open && (ends || !u.waited && ms <= SAME_MS);
            if (same) {
                // Biten fisek yiginini yenileyen modlar da ayni tikte tiklar ama oncesinde bir sey almazlar
                if (way == Way.SLOT || u.inTick == u.tick) {
                    report(new Hit(i == 1, way, ms, true, u.time));
                }
            } else if (tick - u.inTick <= 1 && (time - u.inTime) / 1.0E6 <= QUICK_MS) {
                report(new Hit(i == 1, way, ms, false, u.time));
            }
            u.done = true;
        }
        swapTick = tick;
        swapTime = time;
    }

    /** Paketler tikte bir okunur; sunucu o kullanimi daha islememisse fisek oldugu birazdan belli olur. */
    private void report(Hit h) {
        long at = fired[h.offHand ? 1 : 0];
        if (at != 0 && at - h.used >= 0) {
            found.accept(h);
            return;
        }
        if (pending.size() >= 8) {
            pending.poll();
        }
        pending.add(h);
    }

    /** Sunucu, suzulen oyuncunun bu eliyle fisek kullandigini gordu. */
    void rocket(boolean offHand, long time) {
        fired[offHand ? 1 : 0] = time;
        for (Iterator<Hit> it = pending.iterator(); it.hasNext(); ) {
            Hit h = it.next();
            long wait = time - h.used;
            if (wait > KEEP) {
                it.remove();
            } else if (h.offHand == offHand && wait >= 0) {
                it.remove();
                found.accept(h);
            }
        }
    }
}
