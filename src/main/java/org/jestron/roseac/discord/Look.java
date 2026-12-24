package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Violations;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Discord iletilerinin ortak gorunusu: gullu baslik, renkler, dugmeler. */
final class Look {

    static final String ROSE = "\uD83C\uDF39";
    static final String NAME = ROSE + " RoseAC";
    private static final Pattern VERSION = Pattern.compile("RoseAC \\d+(\\.\\d+)+");
    /** Oyunda da yazilan komutlar (bagla, discord) oldugu gibi kalir. */
    private static final Pattern COMMAND = Pattern.compile("/roseac(?= (?!bagla|discord))");
    /** Discord'da gorunen ad, simgesi ve ana komut (config.yml discord.isim, simge). */
    private static volatile String name = "RoseAC";
    private static volatile String icon = ROSE;
    private static volatile String command = "roseac";
    private static volatile Skin skin = new Skin();
    /** Kartin turu; gitmeden once silinir. */
    private static final String CARD = "_kart";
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

    static void brand(Settings s, Skin look) {
        skin = look;
        name = s.brand;
        icon = s.brandIcon;
        command = s.brandCommand;
    }

    static String name() {
        return name;
    }

    /** "🌹 RoseAC" */
    static String title() {
        return icon.isEmpty() ? name : icon + " " + name;
    }

    static String command() {
        return command;
    }

    static String brand(String s) {
        return skin.words(named(s));
    }

    private static String named(String s) {
        if (!s.contains("/roseac") && !s.contains("RoseAC")) {
            return s;
        }
        String t = s.replace(NAME, title());
        // Baska adin yaninda bu eklentinin surumu yanlis anlasilir
        t = name.equals("RoseAC") ? t : VERSION.matcher(t).replaceAll(Matcher.quoteReplacement(name));
        return COMMAND.matcher(t.replace("RoseAC", name)).replaceAll(Matcher.quoteReplacement("/" + command));
    }

    /** Giden her kartta, dugmede ve formda adi degistirir. "content" oyuncularin ve konsolun yazisidir, dokunulmaz. */
    static JsonElement brand(JsonElement e) {
        if (e.isJsonArray()) {
            JsonArray out = new JsonArray();
            e.getAsJsonArray().forEach(x -> out.add(brand(x)));
            return out;
        }
        if (!e.isJsonObject()) {
            return e;
        }
        JsonObject in = e.getAsJsonObject(), out = new JsonObject();
        if (in.has(CARD)) {
            in = skin.card(in, in.get(CARD).getAsString());
            in.remove(CARD);
        } else if (in.has("style") && in.has("label") && in.has("custom_id")) {
            in = skin.button(in);
        }
        boolean input = in.has("custom_id") || in.has("label");
        for (Map.Entry<String, JsonElement> x : in.entrySet()) {
            JsonElement v = x.getValue();
            String k = x.getKey();
            boolean text = v.isJsonPrimitive() && v.getAsJsonPrimitive().isString();
            boolean own = k.equals("title") || k.equals("description") || k.equals("text") || k.equals("name") || k.equals("label") || k.equals("placeholder") || k.equals("value") && !input;
            // Tamamlama onerileri secilince komuta geri doner
            out.add(k, k.equals("choices") ? v : !text ? brand(v) : own ? new JsonPrimitive(brand(v.getAsString())) : v);
        }
        return out;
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

    /** Kendi gorunusu ayarlanabilen kart. @param id discord-gorunum.yml > kartlar */
    static JsonObject card(String id, String title, String text, int color) {
        JsonObject o = embed(title, text, color);
        o.addProperty(CARD, id);
        return o;
    }

    static JsonObject embed(String title, String text, int color) {
        JsonObject o = Json.object(CARD, "cevap", "color", color, "author", Json.object("name", NAME));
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
