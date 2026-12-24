package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Messages;
import org.jestron.roseac.config.Settings;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Oyun sohbeti ya da yetkili sohbeti ile Discord kanali arasindaki kopru. */
final class Bridge {

    /** Oyundan giden tek satir. player bossa sistem satiridir (giris, cikis, olum). */
    private static final class Entry {
        final String player;
        final String uuid;
        final String text;

        Entry(String player, String uuid, String text) {
            this.player = player;
            this.uuid = uuid;
            this.text = text;
        }
    }

    private static final int MAX_QUEUE = 200;
    private static final Pattern LINK = Pattern.compile("https?://\\S+");
    private static final Pattern TAG = Pattern.compile("<(@[!&]?|#)(\\d+)>");
    private static final Pattern EMOJI = Pattern.compile("<a?(:\\w+:)\\d+>");

    private final RoseAC plugin;
    private final Rest rest;
    /** Yetkili sohbeti mi; degilse herkesin sohbeti. */
    private final boolean staff;
    private final Deque<Entry> queue = new ArrayDeque<>();
    /** Botun kanaldaki webhook'u; bossa daha aranmadi, "-" ise izin yok. */
    private volatile String hook = "";
    private volatile String hookChannel = "";
    private final Deque<Long> inbound = new ArrayDeque<>();

    Bridge(RoseAC plugin, Rest rest, boolean staff) {
        this.plugin = plugin;
        this.rest = rest;
        this.staff = staff;
    }

    private String channel(Settings s) {
        return staff ? s.staffChannel : s.chatChannel;
    }

    void forget() {
        hook = "";
    }

    void say(String player, String uuid, String text) {
        synchronized (queue) {
            if (queue.size() < MAX_QUEUE) {
                queue.add(new Entry(player, uuid, text));
            }
        }
    }

    /** Baglanti adreslerine dokunmadan Discord bicimini etkisizlestirir. */
    static String escape(String s) {
        StringBuilder b = new StringBuilder();
        Matcher m = LINK.matcher(s);
        int at = 0;
        while (m.find()) {
            b.append(Look.plain(s.substring(at, m.start()))).append(m.group().replace("@", "@\u200b"));
            at = m.end();
        }
        return b.append(Look.plain(s.substring(at))).toString();
    }

    /** Webhook adinda Discord'un yasakladigi sozcukler. */
    static String nick(String s) {
        String n = s.replaceAll("(?i)(d)(iscord)", "$1\u200b$2").replaceAll("(?i)(c)(lyde)", "$1\u200b$2").trim();
        return n.isEmpty() ? "?" : Look.cut(n, 80);
    }

    /** Bekleyenleri yollar; kalabalikta tek iletide toplar. @return kanala yazilamiyorsa hata */
    String flush(Settings s) throws IOException {
        List<Entry> work;
        synchronized (queue) {
            if (queue.isEmpty()) {
                return null;
            }
            work = new ArrayList<>(queue);
            queue.clear();
        }
        // Ayni oyuncunun arka arkaya mesajlari birlesir
        List<Entry> parts = new ArrayList<>();
        for (Entry e : work) {
            Entry last = parts.isEmpty() ? null : parts.get(parts.size() - 1);
            if (last != null && !e.player.isEmpty() && last.player.equals(e.player) && last.text.length() + e.text.length() < 1500) {
                parts.set(parts.size() - 1, new Entry(e.player, e.uuid, last.text + "\n" + e.text));
            } else {
                parts.add(e);
            }
        }
        if (parts.size() > 3 || !s.chatFaces || !prepare(s)) {
            StringBuilder b = new StringBuilder();
            for (Entry e : parts) {
                for (String l : e.text.split("\n")) {
                    String line = e.player.isEmpty() ? l : "**" + Look.plain(e.player) + "**: " + l;
                    if (b.length() + line.length() > 1900) {
                        String error = post(s, b.toString());
                        if (error != null) {
                            return error;
                        }
                        b.setLength(0);
                    }
                    b.append(line).append('\n');
                }
            }
            return post(s, b.toString());
        }
        for (Entry e : parts) {
            if (e.player.isEmpty()) {
                String error = post(s, e.text);
                if (error != null) {
                    return error;
                }
                continue;
            }
            JsonObject o = Json.object("content", Look.cut(e.text, 1990), "username", nick(e.player), "allowed_mentions", Json.object("parse", new JsonArray()));
            if (!s.botHead.isEmpty()) {
                o.addProperty("avatar_url", s.botHead.replace("{oyuncu}", e.player.replaceAll("[^A-Za-z0-9_.*-]", "")).replace("{uuid}", e.uuid));
            }
            Http.Reply r = rest.call("POST", hook, o);
            if (r.code == 404 || r.code == 401) {
                // Webhook elle silinmis: yeniden acilir, bu ileti botun adiyla gider
                hook = "";
                return post(s, "**" + Look.plain(e.player) + "**: " + e.text);
            }
        }
        return null;
    }

    private String post(Settings s, String text) throws IOException {
        if (text.trim().isEmpty()) {
            return null;
        }
        Http.Reply r = rest.call("POST", "/channels/" + channel(s) + "/messages",
                Json.object("content", Look.cut(text.trim(), 1990), "allowed_mentions", Json.object("parse", new JsonArray())));
        return r.ok() ? null : r.error();
    }

    /** Kanaldaki kendi webhook'unu bulur ya da acar. */
    private boolean prepare(Settings s) throws IOException {
        if (!hookChannel.equals(channel(s))) {
            hook = "";
            hookChannel = channel(s);
        }
        if (hook.isEmpty()) {
            hook = "-";
            String path = "/channels/" + channel(s) + "/webhooks";
            Http.Reply r = rest.call("GET", path, null);
            JsonElement list = Http.parse(r.body);
            if (r.ok() && list != null && list.isJsonArray()) {
                for (JsonElement e : list.getAsJsonArray()) {
                    use(e.isJsonObject() ? e.getAsJsonObject() : null);
                }
            }
            if (r.ok() && hook.equals("-")) {
                r = rest.call("POST", path, Json.object("name", "RoseAC Sohbet", "avatar", Bot.rose(plugin)));
                if (r.ok()) {
                    use(r.json());
                }
            }
            if (hook.equals("-")) {
                plugin.getLogger().info("Discord sohbeti: oyuncu görünümü için bota Webhook'ları Yönet izni ver. Şimdilik mesajlar botun adıyla gidiyor.");
            }
        }
        return !hook.equals("-");
    }

    private void use(JsonObject o) {
        if (o != null && Json.text(o, "name").equals("RoseAC Sohbet") && !Json.text(o, "token").isEmpty()) {
            hook = "/webhooks/" + Json.text(o, "id") + "/" + Json.text(o, "token");
        }
    }

    // ------------------------------------------------------------------ Discord -> oyun

    /** @param color yazanin rol rengi, "#rrggbb" ya da bos */
    void received(JsonObject m, String name, String color) {
        synchronized (inbound) {
            long now = System.currentTimeMillis();
            while (!inbound.isEmpty() && now - inbound.peek() > 5000) {
                inbound.poll();
            }
            if (inbound.size() >= 15) {
                return;
            }
            inbound.add(now);
        }
        String text = readable(m);
        if (text.isEmpty()) {
            return;
        }
        String clean = name.replaceAll("[\\p{Cntrl}\u00a7]+", "").trim();
        String from = Messages.color(color.isEmpty() ? "&f" : "&" + color) + Look.cut(clean, 32);
        if (staff) {
            plugin.staffChat().fromDiscord(from, text);
            return;
        }
        String shown = plugin.messages().text("sohbet.discorddan", "ad", from, "mesaj", text);
        Sched.later(plugin, () -> Compat.broadcast(shown), 1);
    }

    /** Etiketler ada, ozel emojiler :ad: yazisina doner; ekler belirtilir. */
    /** Etiketlerin yerine adlari. */
    static String names(JsonObject m, String text) {
        Matcher t = TAG.matcher(text);
        StringBuffer b = new StringBuffer();
        while (t.find()) {
            String to = t.group(1).equals("#") ? "#kanal" : t.group(1).equals("@&") ? "@rol" : "@?";
            for (JsonElement e : Json.list(m, "mentions")) {
                JsonObject u = e.getAsJsonObject();
                if (t.group(1).startsWith("@") && Json.text(u, "id").equals(t.group(2))) {
                    to = "@" + (Json.text(u, "global_name").isEmpty() ? Json.text(u, "username") : Json.text(u, "global_name"));
                }
            }
            t.appendReplacement(b, Matcher.quoteReplacement(to));
        }
        t.appendTail(b);
        return EMOJI.matcher(b.toString()).replaceAll("$1");
    }

    static String readable(JsonObject m) {
        String text = names(m, Json.text(m, "content")).replaceAll("[\\p{Cntrl}\u00a7]+", " ").replaceAll(" {2,}", " ").trim();
        int files = Json.list(m, "attachments").size();
        if (files > 0) {
            text = (text + " [" + (files == 1 ? "dosya" : files + " dosya") + "]").trim();
        }
        return Look.cut(text, 256);
    }
}
