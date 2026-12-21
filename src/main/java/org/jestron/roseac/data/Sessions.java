package org.jestron.roseac.data;

import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Cikip giren oyuncunun ihlal puani, dondurmasi ve muafiyeti kaybolmasin diye bir sure saklanir. */
public final class Sessions {

    private static final long KEEP = 60 * 60_000L;

    private static final class Saved {
        double[] vl;
        int[] flags;
        long at;
        long bypassUntil;
        boolean frozen;
    }

    private final Map<UUID, Saved> saved = new ConcurrentHashMap<>();

    public void save(PlayerData d) {
        if (d.totalVl() < 0.5 && !d.frozen && d.bypassUntil <= System.currentTimeMillis()) {
            saved.remove(d.id);
            return;
        }
        Saved s = new Saved();
        s.vl = d.vl.clone();
        s.flags = d.flags.clone();
        s.at = System.currentTimeMillis();
        s.bypassUntil = d.bypassUntil;
        s.frozen = d.frozen;
        saved.put(d.id, s);
    }

    /** Puanlar disarida gecen sure kadar azalmis olarak geri gelir. */
    public void restore(RoseAC plugin, PlayerData d) {
        Saved s = saved.remove(d.id);
        if (s == null || System.currentTimeMillis() - s.at > KEEP) {
            return;
        }
        double minutes = (System.currentTimeMillis() - s.at) / 60_000.0;
        for (CheckType t : CheckType.ALL) {
            int i = t.ordinal();
            d.vl[i] = Math.max(0, s.vl[i] - plugin.checks().get(t).decay * minutes);
            d.flags[i] = s.flags[i];
        }
        d.bypassUntil = s.bypassUntil;
        if (s.frozen) {
            d.frozen = true;
            d.frozenAt = d.player.getLocation();
        }
    }

    public void clean() {
        long now = System.currentTimeMillis();
        saved.values().removeIf(s -> now - s.at > KEEP);
    }
}
