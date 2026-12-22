package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.jestron.roseac.RoseAC;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** OP listesindeki her degisikligi yakalar: komutla, dosyadan ya da gizlice bir eklentiyle verilmis olsa da. */
public final class OpWatch {

    private final RoseAC plugin;
    private Map<UUID, String> known;
    private volatile String lastCommand = "";
    private volatile long lastTime;

    public OpWatch(RoseAC plugin) {
        this.plugin = plugin;
    }

    /** OP komutu goruldu: uyarida kimin verdigi yazsin. */
    public void command(String by, String line) {
        String s = line.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", "").replaceFirst("^minecraft:", "");
        if (s.startsWith("op ") || s.startsWith("deop ")) {
            lastCommand = by + ": /" + s;
            lastTime = System.currentTimeMillis();
        }
    }

    /** Ana is parcaciginda, birkac saniyede bir. */
    public void check() {
        Map<UUID, String> now = new HashMap<>();
        for (OfflinePlayer p : Bukkit.getOperators()) {
            now.put(p.getUniqueId(), p.getName() == null ? p.getUniqueId().toString() : p.getName());
        }
        Map<UUID, String> before = known;
        known = now;
        if (before == null || !plugin.settings().opWatch) {
            return;
        }
        String how = System.currentTimeMillis() - lastTime < 10_000 ? lastCommand : plugin.messages().plain("izleme.op-bilinmiyor");
        for (Map.Entry<UUID, String> e : now.entrySet()) {
            if (!before.containsKey(e.getKey())) {
                plugin.alerts().staff(plugin.messages().text("izleme.op-verildi", "oyuncu", e.getValue(), "nasil", how));
                plugin.discord().op(e.getValue(), true, how);
            }
        }
        for (Map.Entry<UUID, String> e : before.entrySet()) {
            if (!now.containsKey(e.getKey())) {
                plugin.discord().op(e.getValue(), false, how);
            }
        }
    }
}
