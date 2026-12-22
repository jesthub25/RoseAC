package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Violations;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Discord botu: baglanti, kanal denetimi, canli kartlar, durum yazisi ve gunluk ozet. */
final class Bot implements Gateway.Watcher {

    enum State { CONNECTING, NO_GUILD, READY, FAILED }

    private static final String API = System.getProperty("roseac.discord", "https://discord.com/api/v10");
    /** Kanali gor, mesaj gonder, baglanti yerlestir, gecmisi oku. */
    private static final long PERMISSIONS = 1L << 10 | 1L << 11 | 1L << 14 | 1L << 16;
    private static final long MANAGE_ROLES = 1L << 28;

    final RoseAC plugin;
    final Links links;
    final Rest rest;
    final Cards cards;
    private final String token;
    private final String wantedGuild;
    private final boolean starting;
    private final Gateway gateway;
    private final Desk desk;
    private final ScheduledExecutorService worker = pool("RoseAC-bot");
    private final ScheduledExecutorService timer = pool("RoseAC-bot-saat");

    volatile State state = State.CONNECTING;
    /** Son hata; yoksa bos. */
    volatile String problem = "";
    volatile String name = "";
    volatile String app = "";
    volatile String guild = "";
    volatile String guildName = "";
    /** Kanal numarasi -> adi; yazilamayan kanalda hata metni "!" ile baslar. */
    private final Map<String, String> channels = new LinkedHashMap<>();
    private boolean greeted;
    private boolean avatarTried;
    private boolean invited;
    private int summaryDay = -1;
    private long nextSetup;
    private String lastPresence = "";
    private long nextPresence;
    private volatile boolean closed;
    private int drops;

    private static ScheduledExecutorService pool(String name) {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    /** @param starting sunucu acilisi mi, yoksa ayar yenilemesi mi */
    Bot(RoseAC plugin, Settings s, Links links, boolean starting) {
        this.plugin = plugin;
        this.links = links;
        this.token = s.botToken;
        this.wantedGuild = s.botGuild;
        this.starting = starting;
        this.rest = new Rest(API, token);
        this.cards = new Cards(plugin, rest);
        this.desk = new Desk(this);
        this.gateway = new Gateway(rest, token, timer, this::presence, this::event, this);
    }

    void start() {
        Thread t = new Thread(gateway, "RoseAC-bot-baglanti");
        t.setDaemon(true);
        t.start();
        worker.scheduleWithFixedDelay(this::tick, 1, 1, TimeUnit.SECONDS);
    }

    boolean same(Settings s) {
        return token.equals(s.botToken) && wantedGuild.equals(s.botGuild);
    }

    /** Ayarlar yenilendi, baglanti ayni: kanallar yeniden denetlenir. */
    void refresh() {
        synchronized (channels) {
            channels.clear();
        }
        if (state == State.READY || state == State.NO_GUILD) {
            run(this::setup);
        }
    }

    /** Iste arka planda: ag beklemesi oyunu durdurmaz. */
    void run(Runnable r) {
        try {
            worker.execute(() -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    plugin.error(e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
    }

    // ------------------------------------------------------------------ baglanti

    @Override
    public void up(boolean resumed, JsonObject ready) {
        problem = "";
        drops = 0;
        if (resumed) {
            state = guild.isEmpty() ? State.NO_GUILD : State.READY;
            return;
        }
        JsonObject user = Json.child(ready, "user");
        name = Json.text(user, "username");
        app = Json.text(Json.child(ready, "application"), "id");
        boolean bare = Json.text(user, "avatar").isEmpty();
        run(() -> {
            setup();
            if (bare && plugin.settings().botAvatar && !avatarTried) {
                avatarTried = true;
                try {
                    rest.call("PATCH", "/users/@me", Json.object("avatar", rose(plugin)));
                } catch (IOException ignored) {
                    // Yalnizca gorunus; bir sonraki acilista yeniden denenir
                }
            }
        });
    }

    @Override
    public void down(String why, boolean fatal) {
        state = fatal ? State.FAILED : State.CONNECTING;
        if (fatal || !why.startsWith("yeniden") && !why.startsWith("oturum")) {
            problem = why;
            // Tek seferlik kopmalar olagandir; ancak hemen geri baglanamazsa yazilir
            if (fatal || ++drops == 2 && !closed) {
                plugin.getLogger().warning("Discord botu: " + why + (fatal ? "" : ". Yeniden bağlanılıyor."));
            }
        }
    }

    private void event(String type, JsonObject d) {
        if (type.equals("INTERACTION_CREATE")) {
            desk.handle(d);
        }
    }

    /** Sunucuyu bulur, komutlari yukler, kanallari denetler. */
    private void setup() {
        nextSetup = System.currentTimeMillis() + 20_000;
        try {
            Http.Reply r = rest.call("GET", "/users/@me/guilds", null);
            JsonElement list = Http.parse(r.body);
            if (!r.ok() || list == null || !list.isJsonArray()) {
                problem = "Sunucu listesi alınamadı: " + r.error();
                return;
            }
            Map<String, String> in = new LinkedHashMap<>();
            for (JsonElement e : list.getAsJsonArray()) {
                if (e.isJsonObject()) {
                    in.put(Json.text(e.getAsJsonObject(), "id"), Json.text(e.getAsJsonObject(), "name"));
                }
            }
            String id = !wantedGuild.isEmpty() ? wantedGuild : in.size() == 1 ? in.keySet().iterator().next() : "";
            if (!in.containsKey(id)) {
                guild = "";
                state = State.NO_GUILD;
                problem = in.isEmpty() ? "" : id.isEmpty() ? "Bot birden çok Discord sunucusunda; config.yml'de sunucu-id yaz" : "Bot, sunucu-id'deki Discord sunucusunda değil";
                if (!invited) {
                    invited = true;
                    plugin.getLogger().info("Discord botu hazır ama " + (problem.isEmpty() ? "hiçbir Discord sunucusunda değil" : "sunucuyu bulamadı (" + problem + ")")
                            + ". Davet bağlantısı: " + invite());
                }
                return;
            }
            guildName = in.get(id);
            problem = "";
            r = rest.call("PUT", "/applications/" + app + "/guilds/" + id + "/commands", Desk.commands(plugin));
            if (!r.ok()) {
                problem = r.code == 403 ? "Komutlar yüklenemedi: botu davet bağlantısıyla yeniden ekle" : "Komutlar yüklenemedi: " + r.error();
                plugin.getLogger().warning("Discord botu: " + problem);
            }
            guild = id;
            Settings s = plugin.settings();
            check(s.botAlertChannel);
            check(s.botPunishChannel);
            boolean was = state == State.READY;
            state = State.READY;
            if (!was) {
                plugin.getLogger().info("Discord botu bağlandı: " + name + " -> " + guildName);
            }
            if (!greeted) {
                greeted = true;
                if (s.botAlertChannel.isEmpty()) {
                    plugin.getLogger().info("Discord botu: uyarılar için config.yml'de discord.bot.kanal yaz.");
                } else if (s.botPower) {
                    say(false, starting ? "\uD83D\uDFE2 Sunucu açıldı" : "\uD83D\uDFE2 Bot bağlandı", "Koruma düzeyi **" + Look.plain(plugin.checks().level) + "**, "
                            + plugin.activeChecks() + " kontrol açık. Komutlar için `/roseac yardim`", Look.GREEN);
                }
            }
        } catch (IOException e) {
            problem = "Discord'a ulaşılamadı: " + e.getMessage();
        }
    }

    private void check(String id) throws IOException {
        if (id.isEmpty() || channel(id) != null) {
            return;
        }
        Http.Reply r = rest.call("GET", "/channels/" + id, null);
        JsonObject o = r.json();
        String text = Json.text(o, "name");
        if (!r.ok()) {
            text = r.code == 403 ? "!bot bu kanalı göremiyor, kanal izinlerinden botu ekle" : r.code == 404 ? "!böyle bir kanal yok, ID'yi yeniden kopyala" : "!" + r.error();
        } else if (!Json.text(o, "guild_id").equals(guild)) {
            text = "!kanal başka bir Discord sunucusunda";
        } else if (Json.number(o, "type", 0) != 0 && Json.number(o, "type", 0) != 5 && Json.number(o, "type", 0) < 10) {
            text = "!bu bir metin kanalı değil";
        }
        if (text.startsWith("!")) {
            plugin.getLogger().warning("Discord kanalı " + id + ": " + text.substring(1));
        }
        synchronized (channels) {
            channels.put(id, text);
        }
    }

    /** @return kanalin adi, "!" ile baslayan hata ya da henuz bakilmadiysa null */
    String channel(String id) {
        synchronized (channels) {
            return channels.get(id);
        }
    }

    private void broken(String id, String why) {
        synchronized (channels) {
            channels.put(id, "!" + (why.startsWith("HTTP 403") ? "bot bu kanala yazamıyor: Mesaj Gönder ve Bağlantı Yerleştir izinlerini ver" : why));
        }
        plugin.getLogger().warning("Discord kanalı " + id + ": " + why);
        // Izin duzeltilince kendiliginden yeniden denenir
        timer.schedule(() -> {
            synchronized (channels) {
                channels.remove(id);
            }
            run(this::setup);
        }, 5, TimeUnit.MINUTES);
    }

    /** Bu kanala su an yazilabiliyor mu. */
    boolean usable(String channel) {
        String c = channel.isEmpty() ? null : channel(channel);
        return state == State.READY && c != null && !c.startsWith("!");
    }

    String invite() {
        long p = PERMISSIONS | (plugin.settings().botLinkRole.isEmpty() ? 0 : MANAGE_ROLES);
        return app.isEmpty() ? "" : "https://discord.com/oauth2/authorize?client_id=" + app + "&scope=bot+applications.commands&permissions=" + p;
    }

    // ------------------------------------------------------------------ duzenli isler

    private void tick() {
        try {
            long now = System.currentTimeMillis();
            Settings s = plugin.settings();
            if (state == State.NO_GUILD && now > nextSetup) {
                setup();
            }
            if (state != State.READY) {
                return;
            }
            if (usable(s.botAlertChannel)) {
                String error = cards.flush(s, false);
                if (error != null) {
                    broken(s.botAlertChannel, error);
                }
            }
            if (now > nextPresence) {
                nextPresence = now + 30_000;
                String p = status();
                if (!p.equals(lastPresence)) {
                    lastPresence = p;
                    gateway.present();
                }
            }
            Calendar c = Calendar.getInstance();
            int day = c.get(Calendar.DAY_OF_YEAR), minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
            if (s.botSummary >= 0 && minute == s.botSummary && summaryDay != day) {
                summaryDay = day;
                if (usable(s.botAlertChannel)) {
                    plugin.log().summary(86_400_000L, x -> run(() -> post(false, Look.message(Desk.summary(plugin, x)))));
                }
            }
        } catch (IOException e) {
            problem = "Gönderilemedi: " + e.getMessage();
        } catch (RuntimeException e) {
            plugin.error(e);
        }
    }

    private String status() {
        return Look.cut(plugin.settings().botStatus.replace("{oyuncu}", String.valueOf(plugin.all().size()))
                .replace("{tps}", String.format(Locale.ROOT, "%.0f", plugin.health().tps())).replace("{uyari}", String.valueOf(plugin.violations().total.get())), 120);
    }

    private JsonObject presence() {
        String text = status();
        JsonArray acts = text.trim().isEmpty() || text.equals("null") ? new JsonArray() : Json.array(Json.object("name", "RoseAC", "type", 4, "state", text));
        return Json.object("since", null, "activities", acts, "status", "online", "afk", false);
    }

    // ------------------------------------------------------------------ gonderme

    /** Uyari ya da ceza kanalina ileti; yalniz arka plan is parcaciginda cagrilir. */
    void post(boolean punish, JsonObject message) {
        Settings s = plugin.settings();
        String channel = punish ? s.botPunishChannel : s.botAlertChannel;
        if (!usable(channel)) {
            return;
        }
        try {
            Http.Reply r = rest.call("POST", "/channels/" + channel + "/messages", message);
            if (!r.ok()) {
                broken(channel, r.error());
            }
        } catch (IOException e) {
            problem = "Gönderilemedi: " + e.getMessage();
        }
    }

    void say(boolean punish, String title, String text, int color) {
        JsonObject e = Look.embed(title, text, color);
        Look.time(e, System.currentTimeMillis());
        post(punish, Look.message(e));
    }

    void punishment(Violations.Record r, String kind, String reason, boolean ban) {
        cards.note(r.player, "\u26A0\uFE0F Ceza: **" + Look.plain(kind) + "** (" + Look.plain(r.check) + ")", true);
        run(() -> {
            Settings s = plugin.settings();
            JsonObject e = Look.embed((ban ? "\uD83D\uDD28 " : "\uD83D\uDC62 ") + Look.plain(r.player) + ": " + Look.plain(kind), "", Look.RED);
            Look.head(e, s, r.player, r.uuid);
            Look.field(e, "Sebep", Look.plain(reason));
            if (r.place != null) {
                Look.field(e, "Kontrol", Look.plain(r.check) + " (VL " + Alerts.number(r.vl) + ")");
                Look.field(e, "Ayrıntı", Look.code(r.detail));
                Look.facts(e, r);
            } else {
                Look.field(e, "Yapan", Look.plain(r.check));
                if (!r.detail.isEmpty()) {
                    Look.field(e, "Süre", Look.plain(r.detail));
                }
            }
            Look.time(e, r.time);
            JsonObject history = Look.button(Look.GRAY_BUTTON, "Geçmiş", "\uD83D\uDCDC", "gecmis|" + r.player);
            JsonObject m = !s.botButtons ? Look.message(e) : Look.message(e, ban ? Look.row(history, Look.button(Look.GREEN_BUTTON, "Affet", "\uD83D\uDD4A\uFE0F", "af|" + r.player)) : Look.row(history));
            if (!s.discordPing.isEmpty()) {
                m.addProperty("content", s.discordPing);
                m.add("allowed_mentions", Json.object("parse", Json.array("everyone", "roles")));
            }
            post(true, m);
        });
    }

    /** Eslesen yetkiliye rol verir ya da geri alir. */
    void role(String user, boolean give) {
        String role = plugin.settings().botLinkRole;
        if (role.isEmpty() || state != State.READY) {
            return;
        }
        run(() -> {
            try {
                Http.Reply r = rest.call(give ? "PUT" : "DELETE", "/guilds/" + guild + "/members/" + user + "/roles/" + role, null);
                if (!r.ok()) {
                    problem = "Rol verilemedi: botun rolü verilecek rolün üstünde olmalı ve Rolleri Yönet izni gerekir";
                    plugin.getLogger().warning("Discord botu: " + problem + " (" + r.error() + ")");
                }
            } catch (IOException e) {
                problem = "Rol verilemedi: " + e.getMessage();
            }
        });
    }

    /** Durum satirlari icin sorunlar. */
    List<String> problems() {
        List<String> out = new ArrayList<>();
        if (!problem.isEmpty()) {
            out.add(problem);
        }
        return out;
    }

    static String rose(RoseAC plugin) throws IOException {
        try (InputStream in = plugin.getResource("gul.png")) {
            if (in == null) {
                throw new IOException("gul.png yok");
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] part = new byte[4096];
            int n;
            while ((n = in.read(part)) > 0) {
                b.write(part, 0, n);
            }
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(b.toByteArray());
        }
    }

    /** @param stopping sunucu kapaniyor mu; yalniz bot degisiyorsa haber verilmez */
    void close(boolean stopping) {
        closed = true;
        if (state == State.READY) {
            run(() -> {
                try {
                    if (usable(plugin.settings().botAlertChannel)) {
                        cards.flush(plugin.settings(), true);
                    }
                } catch (IOException ignored) {
                    // Kapanirken beklenmez
                }
                if (stopping && plugin.settings().botPower) {
                    say(false, "\uD83D\uDD34 Sunucu kapandı", "", Look.GRAY);
                }
            });
        }
        worker.shutdown();
        try {
            if (!worker.awaitTermination(4, TimeUnit.SECONDS)) {
                worker.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        desk.close();
        gateway.close();
        timer.shutdownNow();
    }
}
