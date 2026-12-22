package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Violations;

import java.time.Instant;
import java.util.Locale;

/** Discord iletilerinin ortak gorunusu: gullu baslik, renkler, dugmeler. */
final class Look {

    static final String ROSE = "\uD83C\uDF39";
    static final String NAME = ROSE + " RoseAC";
    static final int RED = 0xFF2E63;
    static final int AMBER = 0xF5A623;
    static final int DARK = 0x8F1239;
    static final int GREEN = 0x4CAF50;
    static final int GRAY = 0x6B7280;

    static final int BLUE_BUTTON = 1;
    static final int GRAY_BUTTON = 2;
    static final int GREEN_BUTTON = 3;
    static final int RED_BUTTON = 4;
    /** Dugme ve pencere kimliklerinin basi: "rac|islem|oyuncu|ek". */
    static final String ID = "rac|";

    private Look() {
    }

    /** Discord bicimlendirmesini etkisizlestirir: "_Ad_" egik yazilmasin, kimse etiketlenmesin. */
    static String plain(String s) {
        return s.replaceAll("([\\\\*_~`|>#\\[\\]()])", "\\\\$1").replace("@", "@\u200b").replaceAll("[\r\n]+", " ");
    }

    /** Satirlari koruyarak {@link #plain}. */
    static String lines(String s) {
        StringBuilder b = new StringBuilder();
        for (String l : s.split("\n")) {
            b.append(b.length() == 0 ? "" : "\n").append(plain(l));
        }
        return b.toString();
    }

    static String code(String s) {
        return "`" + s.replace('`', '\'').replaceAll("[\r\n]+", " ") + "`";
    }

    static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "\u2026";
    }

    static JsonObject embed(String title, String text, int color) {
        JsonObject o = Json.object("color", color, "author", Json.object("name", NAME));
        if (title != null) {
            o.addProperty("title", cut(title, 250));
        }
        if (text != null && !text.isEmpty()) {
            o.addProperty("description", cut(text, 4000));
        }
        return o;
    }

    static void field(JsonObject embed, String name, String value) {
        field(embed, name, value, true);
    }

    /** Kendi satirinda duran alan. */
    static void wide(JsonObject embed, String name, String value) {
        field(embed, name, value, false);
    }

    private static void field(JsonObject embed, String name, String value, boolean inline) {
        if (!embed.has("fields")) {
            embed.add("fields", new JsonArray());
        }
        embed.getAsJsonArray("fields").add(Json.object("name", name, "value", value.trim().isEmpty() ? "-" : cut(value, 1000), "inline", inline));
    }

    static void head(JsonObject embed, Settings s, String player, String uuid) {
        if (!s.botHead.isEmpty()) {
            embed.add("thumbnail", Json.object("url", s.botHead.replace("{oyuncu}", player.replaceAll("[^A-Za-z0-9_.*-]", "")).replace("{uuid}", uuid)));
        }
    }

    /** Isaret anindaki olcumler. */
    static void facts(JsonObject embed, Violations.Record r) {
        field(embed, "Ping", r.ping + " ms");
        field(embed, "TPS", String.format(Locale.ROOT, "%.1f", r.tps));
        field(embed, "Sürüm", plain(ClientName.of(r.protocol) + (r.brand.equals("?") ? "" : " (" + cut(r.brand, 30) + ")")));
        field(embed, "Konum", plain(r.world) + " " + r.x + " " + r.y + " " + r.z);
        field(embed, "Can", Alerts.number(r.health));
        field(embed, "Toplam işaret", String.valueOf(r.flags));
    }

    static void time(JsonObject embed, long ms) {
        embed.addProperty("timestamp", Instant.ofEpochMilli(ms).toString());
    }

    static void footer(JsonObject embed, String text) {
        embed.add("footer", Json.object("text", cut(text, 2000)));
    }

    /** Doluluk cubugu, 10 kutu. */
    static String bar(double value, double limit) {
        int full = limit <= 0 ? 0 : (int) Math.max(0, Math.min(10, Math.round(10 * value / limit)));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            b.append(i < full ? '\u25b0' : '\u25b1');
        }
        return b.toString();
    }

    static JsonObject button(int style, String label, String emoji, String action) {
        return Json.object("type", 2, "style", style, "label", label, "custom_id", cut(ID + action, 100), "emoji", Json.object("name", emoji));
    }

    static JsonObject row(Object... buttons) {
        return Json.object("type", 1, "components", Json.array(buttons));
    }

    static JsonObject message(JsonObject embed, JsonObject... rows) {
        JsonObject o = Json.object("embeds", Json.array(embed), "allowed_mentions", Json.object("parse", new JsonArray()));
        o.add("components", Json.array((Object[]) rows));
        return o;
    }

    /** Ikinci sira: daha seyrek kullanilanlar. */
    static JsonObject moreButtons(String player) {
        return row(button(GREEN_BUTTON, "Temiz", "\u2705", "temiz|" + player), button(GRAY_BUTTON, "Uyar", "\u26A0\uFE0F", "uyar|" + player),
                button(GRAY_BUTTON, "Envanter", "\uD83C\uDF92", "envanter|" + player), button(GRAY_BUTTON, "Sicil", "\uD83D\uDDC2\uFE0F", "sicil|" + player));
    }

    static JsonObject suspectButtons(String player) {
        return row(button(GRAY_BUTTON, "Profil", "\uD83D\uDC64", "profil|" + player), button(GRAY_BUTTON, "Geçmiş", "\uD83D\uDCDC", "gecmis|" + player),
                button(BLUE_BUTTON, "Dondur", "\u2744\uFE0F", "dondur|" + player), button(RED_BUTTON, "At", "\uD83D\uDC62", "at|" + player),
                button(RED_BUTTON, "Yasakla", "\uD83D\uDD28", "ban|" + player));
    }
}
