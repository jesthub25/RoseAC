package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Violations;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Webhook: uyarilar ve cezalar ayri kuyrukta, birkac saniyede bir en fazla 10'ar kayitlik iletiler halinde gider. */
final class Webhook {

    private final RoseAC plugin;
    private final Deque<JsonObject> alerts = new ArrayDeque<>();
    private final Deque<JsonObject> punishments = new ArrayDeque<>();
    /** Yasaklar ve aflar. */
    private final Deque<JsonObject> bans = new ArrayDeque<>();
    private final Deque<JsonObject> mutes = new ArrayDeque<>();
    private final Set<String> dressed = new HashSet<>();
    private long pauseUntil;
    private long lastLog;
    /** Son hata; yoksa bos. */
    volatile String problem = "";

    Webhook(RoseAC plugin) {
        this.plugin = plugin;
    }

    void violation(Violations.Record r) {
        add(alerts, plugin.settings().alertWebhook, embed(r, r.check + " \u2022 VL " + Alerts.number(r.vl) + "/" + Alerts.number(r.limit), r.description, Look.AMBER));
    }

    void punishment(Violations.Record r, String kind, String reason) {
        add(punishments, plugin.settings().punishWebhook, embed(r, kind + " (" + r.check + ")", reason, Look.RED));
    }

    void text(boolean punish, JsonObject embed) {
        add(punish ? punishments : alerts, punish ? plugin.settings().punishWebhook : plugin.settings().alertWebhook, embed);
    }

    /** Yasaklar kendi adresine (discord.aktif kapaliyken de), yoksa cezalarin adresine gider. */
    void ban(JsonObject embed) {
        put(bans, embed);
    }

    /** Yalniz kendi adresi doluysa. */
    void mute(JsonObject embed) {
        put(mutes, embed);
    }

    private void add(Deque<JsonObject> queue, String url, JsonObject embed) {
        if (plugin.settings().discord && !url.isEmpty()) {
            put(queue, embed);
        }
    }

    private static void put(Deque<JsonObject> queue, JsonObject embed) {
        synchronized (queue) {
            if (queue.size() < 200) {
                queue.add(embed);
            }
        }
    }

    private static JsonObject embed(Violations.Record r, String title, String text, int color) {
        JsonObject o = Look.embed(Look.plain(r.player) + " | " + Look.plain(title), Look.plain(text) + (r.detail.isEmpty() ? "" : "\n" + Look.code(r.detail)), color);
        if (r.place != null) {
            Look.footer(o, String.format(Locale.ROOT, "ping %d ms | TPS %.1f | %s | %s %d %d %d", r.ping, r.tps, ClientName.of(r.protocol), r.world, r.x, r.y, r.z));
        }
        Look.time(o, r.time);
        return o;
    }

    void flush() {
        Settings s = plugin.settings();
        flush(s, bans, !s.banWebhook.isEmpty() ? s.banWebhook : s.discord ? s.punishWebhook : "", s.banPing);
        flush(s, mutes, s.muteWebhook, "");
        // Cezalar once: Discord sinirina takilinca uyarilar bekler.
        flush(s, punishments, s.punishWebhook, s.discordPing);
        flush(s, alerts, s.alertWebhook, "");
    }

    private void flush(Settings s, Deque<JsonObject> queue, String url, String ping) {
        if (System.currentTimeMillis() < pauseUntil) {
            return;
        }
        List<JsonObject> part = new ArrayList<>();
        synchronized (queue) {
            while (!queue.isEmpty() && part.size() < 10) {
                part.add(queue.poll());
            }
        }
        if (part.isEmpty() || url.isEmpty()) {
            return;
        }
        // Af ve suresi dolan yasak kimseyi etiketlemez
        boolean loud = !ping.isEmpty() && part.stream().anyMatch(o -> Json.number(o, "color", 0) == Look.RED);
        try {
            if (s.discordAvatar.isEmpty() && dressed.add(url)) {
                dress(url);
            }
            Http.Reply r = Http.send("POST", url, "", body(s, part, loud ? ping : "").toString());
            if (r.code == 429) {
                pauseUntil = System.currentTimeMillis() + r.retryAfter();
                back(queue, part);
            } else if (!r.ok()) {
                error(r.error() + (r.code == 401 || r.code == 404 ? " - webhook adresi yanlış ya da silinmiş" : ""));
            } else {
                problem = "";
            }
        } catch (IOException | RuntimeException e) {
            // Baglanti gelince yeniden denenir
            back(queue, part);
            pauseUntil = System.currentTimeMillis() + 15_000;
            error("bağlantı kurulamadı (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static void back(Deque<JsonObject> queue, List<JsonObject> part) {
        synchronized (queue) {
            for (int i = part.size() - 1; i >= 0; i--) {
                queue.addFirst(part.get(i));
            }
        }
    }

    /** Webhook'un resmi yoksa gul logosu verilir; olmazsa ileti yine de gider. */
    private void dress(String url) {
        try {
            Http.Reply r = Http.send("GET", url, "", null);
            JsonObject o = r.json();
            if (r.ok() && o.has("token") && Json.text(o, "avatar").isEmpty()) {
                Http.send("PATCH", url.replaceAll("\\?.*", ""), "", Json.object("avatar", Bot.rose(plugin)).toString());
            }
        } catch (IOException | RuntimeException ignored) {
            // Yalnizca gorunus
        }
    }

    private static JsonObject body(Settings s, List<JsonObject> embeds, String ping) {
        JsonArray parse = ping.isEmpty() ? new JsonArray() : Json.array("everyone", "roles");
        String name = s.discordName.trim();
        JsonObject o = Json.object("username", name.isEmpty() || name.equals("RoseAC") ? Look.NAME : name, "allowed_mentions", Json.object("parse", parse), "embeds", embeds);
        if (!s.discordAvatar.isEmpty()) {
            o.addProperty("avatar_url", s.discordAvatar);
        }
        if (!ping.isEmpty()) {
            o.addProperty("content", ping);
        }
        return o;
    }

    private void error(String m) {
        problem = m;
        long now = System.currentTimeMillis();
        if (now - lastLog > 300_000) {
            lastLog = now;
            plugin.getLogger().warning("Discord webhook gönderilemedi: " + m);
        }
    }
}
