package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.config.Settings;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Kendini guncelleyen durum iletisi. Ileti numarasi saklanir: yeniden baslatmada yeni ileti atilmaz. */
final class Panel {

    static final long EVERY = 60_000L;

    private final RoseAC plugin;
    private final Rest rest;
    private final long started = System.currentTimeMillis();
    private long next;

    Panel(RoseAC plugin, Rest rest) {
        this.plugin = plugin;
        this.rest = rest;
    }

    /** Gizlenen (vanish) yetkililer sayilmaz; yaygin gizlilik eklentilerinin ortak isareti. */
    static boolean hidden(Player p) {
        for (MetadataValue m : p.getMetadata("vanished")) {
            if (m.asBoolean()) {
                return true;
            }
        }
        return false;
    }

    static List<String> online() {
        List<String> out = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!hidden(p)) {
                out.add(p.getName());
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** Herkesin gorebilecegi durum: panel ve /sunucu. */
    JsonObject embed(boolean up) {
        Settings s = plugin.settings();
        boolean gate = plugin.gate().closed();
        List<String> names = up ? online() : new ArrayList<>();
        JsonObject e = Look.card("panel", Look.plain(s.panelName), !up ? "\uD83D\uDD34 **Kapalı**" : gate ? "\uD83D\uDFE0 **Bakımda:** " + Look.plain(plugin.gate().reason()) : "\uD83D\uDFE2 **Açık**",
                !up ? Look.GRAY : gate ? Look.AMBER : Look.GREEN);
        if (!s.panelAddress.isEmpty()) {
            Look.field(e, "Adres", Look.code(s.panelAddress));
        }
        Look.field(e, "Sürüm", ClientName.of(ServerVersion.protocol()));
        if (up) {
            Look.field(e, "Oyuncu", names.size() + "/" + Bukkit.getMaxPlayers());
            Look.field(e, "TPS", String.format(Locale.ROOT, "%.1f", plugin.health().tps()));
            Look.field(e, "Açılış", "<t:" + started / 1000 + ":R>");
            if (plugin.countdown().running()) {
                Look.field(e, "Kapanış", "<t:" + (System.currentTimeMillis() / 1000 + plugin.countdown().left()) + ":R>");
            }
            if (s.panelPlayers && !names.isEmpty()) {
                StringBuilder b = new StringBuilder();
                for (String n : names) {
                    if (b.length() + n.length() > 850) {
                        b.append(" ...");
                        break;
                    }
                    b.append(b.length() == 0 ? "" : ", ").append(Look.plain(n));
                }
                Look.wide(e, "Çevrimiçi", b.toString());
            }
            String line = Chart.spark(plugin.stats().last(1440), 40);
            if (line.length() > 3) {
                Look.wide(e, "Son 24 saat", "`" + line + "`");
            }
        }
        Look.time(e, System.currentTimeMillis());
        return e;
    }

    /** @return kanala yazilamiyorsa hata */
    String tick(Settings s, boolean force) throws IOException {
        long now = System.currentTimeMillis();
        if (!force && now < next) {
            return null;
        }
        next = now + EVERY;
        return send(s, embed(true));
    }

    String send(Settings s, JsonObject embed) throws IOException {
        JsonObject m = Look.message(embed);
        String path = "/channels/" + s.panelChannel + "/messages", key = "panel." + s.panelChannel, id = plugin.state().text(key);
        if (!id.isEmpty()) {
            Http.Reply r = rest.call("PATCH", path + "/" + id, m);
            if (r.ok()) {
                return null;
            }
            if (r.code != 404) {
                return r.error();
            }
        }
        Http.Reply r = rest.call("POST", path, m);
        if (!r.ok()) {
            return r.error();
        }
        plugin.state().set(key, Json.text(r.json(), "id"));
        return null;
    }
}
