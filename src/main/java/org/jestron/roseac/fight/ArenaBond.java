package org.jestron.roseac.fight;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/** Kendi kurallari olan mac eklentisi: oyuncu su an macta mi. */
final class ArenaBond extends Bond {

    private final String manager;
    private final String question;
    private final boolean byId;
    private Method getter;
    private Method asks;

    /** @param byId soru oyuncunun kimligiyle mi sorulur */
    ArenaBond(String plugin, String manager, String question, boolean byId, Logger log) {
        super(plugin, log);
        this.manager = manager;
        this.question = question;
        this.byId = byId;
    }

    @Override
    void bind(Plugin p) throws ReflectiveOperationException {
        getter = method(p.getClass(), manager);
        asks = method(getter.getReturnType(), question, byId ? UUID.class : Player.class);
    }

    boolean has(Player player) {
        Plugin p = on();
        if (p == null) {
            return false;
        }
        try {
            Object m = getter.invoke(p), r = m == null ? null : asks.invoke(m, byId ? player.getUniqueId() : player);
            return r != null && !Boolean.FALSE.equals(r);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(p, e);
            return false;
        }
    }
}
