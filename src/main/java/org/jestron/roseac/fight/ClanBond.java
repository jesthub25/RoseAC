package org.jestron.roseac.fight;

import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/** ClanSwordPlugin: ayni klan ve dost klan. Klan kayitlari onda is parcacigi guvenli tutulur. */
final class ClanBond extends Bond {

    private Method clans;
    private Method allies;
    private Method clan;
    private Method title;
    private Method allied;

    ClanBond(Logger log) {
        super("ClanSwordPlugin", log);
    }

    @Override
    void bind(Plugin p) throws ReflectiveOperationException {
        clans = method(p.getClass(), "getClanManager");
        allies = method(p.getClass(), "getAllyManager");
        clan = method(clans.getReturnType(), "getPlayerClan", UUID.class);
        title = method(clan.getReturnType(), "getName");
        allied = method(allies.getReturnType(), "isAllied", String.class, String.class);
    }

    boolean friends(UUID a, UUID b) {
        Plugin p = on();
        if (p == null) {
            return false;
        }
        try {
            Object all = clans.invoke(p), x = all == null ? null : clan.invoke(all, a), y = x == null ? null : clan.invoke(all, b);
            if (y == null) {
                return false;
            }
            return x == y || Boolean.TRUE.equals(allied.invoke(allies.invoke(p), title.invoke(x), title.invoke(y)));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(p, e);
            return false;
        }
    }
}
