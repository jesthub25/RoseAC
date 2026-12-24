package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Violations;

import java.util.List;

/** Yasak ve af iletileri; bot ile webhook ayni gorunumu kullanir. */
final class BanCards {

    private BanCards() {
    }

    static String who(Ban b) {
        return Look.plain(b.shown());
    }

    private static String length(Ban b) {
        return b.until == 0 ? "süresiz" : Punishments.format(b.length()) + ", bitiş <t:" + b.until / 1000 + ":f>";
    }

    /** @param r otomatik yasakta yakalandigi an; yoksa null */
    static JsonObject given(Settings s, Ban b, Violations.Record r) {
        JsonObject e = Look.card("ban", "\uD83D\uDD28 " + who(b) + " yasaklandı" + (b.address() ? " (IP)" : ""), "", Look.RED);
        head(e, s, b);
        Look.wide(e, "Sebep", Look.plain(b.reason));
        Look.field(e, "Süre", length(b));
        Look.field(e, "Yetkili", Look.plain(b.by));
        Look.field(e, "Nereden", Look.plain(b.source));
        if (r != null && r.place != null) {
            Look.field(e, "Kontrol", Look.plain(r.check) + " (VL " + Alerts.number(r.vl) + ")");
            if (!r.detail.isEmpty()) {
                Look.wide(e, "Ayrıntı", Look.code(r.detail));
            }
            Look.facts(e, r);
        }
        number(e, b);
        Look.time(e, b.time);
        return e;
    }

    /** @param expired suresi doldu */
    static JsonObject lifted(Settings s, Ban b, boolean expired) {
        JsonObject e = Look.card("ban-kalkti", expired ? "\u23F3 " + who(b) + ": yasağının süresi doldu" : "\uD83D\uDD4A\uFE0F " + who(b) + " affedildi" + (b.address() ? " (IP)" : ""), "", Look.GREEN);
        head(e, s, b);
        if (!expired) {
            Look.field(e, "Affeden", Look.plain(b.removedBy));
            if (!b.removedReason.isEmpty()) {
                Look.field(e, "Af sebebi", Look.plain(b.removedReason));
            }
        }
        if (!b.by.isEmpty()) {
            Look.wide(e, "Yasağın sebebi", Look.plain(b.reason));
            Look.field(e, "Yasaklayan", Look.plain(b.by));
            Look.field(e, "Yasaklandığı an", "<t:" + b.time / 1000 + ":f>");
            Look.field(e, "Verilen süre", length(b));
        }
        number(e, b);
        Look.time(e, Math.max(b.removedAt, b.time));
        return e;
    }

    private static void head(JsonObject e, Settings s, Ban b) {
        if (!b.name.isEmpty()) {
            Look.head(e, s, b.name, b.address() ? "" : b.uuid);
        }
    }

    private static void number(JsonObject e, Ban b) {
        if (b.number() != 0) {
            Look.footer(e, "Yasak no: #" + b.number());
        }
    }

    /** @param all yeniden eskiye */
    static JsonObject history(Settings s, String player, Ban now, List<Ban> all) {
        StringBuilder t = new StringBuilder();
        for (Ban b : all) {
            String line = (now != null && now.number() == b.number() ? "\uD83D\uDD28" : "\u25AB\uFE0F") + " <t:" + b.time / 1000 + ":d> **" + Look.plain(Look.cut(b.reason, 100)) + "** "
                    + (b.until == 0 ? "süresiz" : Punishments.format(b.length())) + " (" + Look.plain(b.by) + ")"
                    + (b.removedBy == null ? "" : "\n\u2003\u21B3 " + (b.removedReason.isEmpty() ? "kaldırıldı" : Look.plain(b.removedReason)) + " (" + Look.plain(b.removedBy) + ")") + "\n";
            if (t.length() + line.length() < 3500) {
                t.append(line);
            }
        }
        JsonObject e = Look.embed(Look.plain(player) + (now == null ? ": yasaklı değil" : ": yasaklı"), all.isEmpty() ? "Hiç yasaklanmamış." : t.toString(), now == null ? Look.GREEN : Look.RED);
        Look.head(e, s, player, now == null || !now.known() ? "" : now.uuid);
        if (now != null) {
            Look.wide(e, "Sebep", Look.plain(now.reason));
            Look.field(e, "Süre", length(now));
            Look.field(e, "Yetkili", Look.plain(now.by));
            Look.field(e, "Nereden", Look.plain(now.source));
            number(e, now);
        }
        return e;
    }
}
