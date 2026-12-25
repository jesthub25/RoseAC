package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.ReportTable.Suspect;
import org.jestron.roseac.violation.Tickets;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Discord botu: baglanti, kanal denetimi, canli kartlar, durum yazisi ve gunluk ozet. */
final class Bot implements Gateway.Watcher {

    private static final class Role {
        int color;
        int position;
        boolean administrator;
    }

    enum State { CONNECTING, NO_GUILD, READY, FAILED }

    static final String API = System.getProperty("roseac.discord", "https://discord.com/api/v10");
    /** Kanali gor, mesaj gonder, baglanti yerlestir, gecmisi oku, dosya ekle, tepki ver. */
    private static final long PERMISSIONS = 1L << 10 | 1L << 11 | 1L << 14 | 1L << 16 | 1L << 15 | 1L << 6;
    private static final long MANAGE_ROLES = 1L << 28;
    private static final long MANAGE_WEBHOOKS = 1L << 29;
    /** GUILD_MESSAGES + MESSAGE_CONTENT. */
    private static final int READ_MESSAGES = 1 << 9 | 1 << 15;

    final RoseAC plugin;
    final Links links;
    final Rest rest;
    final Cards cards;
    final ControlCards controls;
    final Console console;
    final Panel panel;
    private final Bridge bridge;
    private final Bridge staffBridge;
    private final Alarm alarm;
    /** Sunucudaki roller: rengi, sirasi ve yonetici olup olmadigi. */
    private final Map<String, Role> roles = new ConcurrentHashMap<>();
    private volatile String owner = "";
    private final boolean reading;
    private long nextStream;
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
    /** Botun kendi kullanici numarasi. */
    volatile String self = "";
    /** Sunucudaki izinleri; bilinmiyorsa hepsi var sayilir. */
    volatile long rights = -1;
    /** Baglanti acik; kurulum bitmemis olabilir. */
    private volatile boolean linked;
    volatile String guild = "";
    volatile String guildName = "";
    /** Kanal numarasi -> adi; yazilamayan kanalda hata metni "!" ile baslar. */
    private final Map<String, String> channels = new LinkedHashMap<>();
    private volatile boolean greeted;
    private boolean avatarTried;
    private boolean invited;
    private int summaryDay = -1;
    private long nextSetup;
    private volatile long nextRefusal;
    private long nextRoles;
    private String lastPresence = "";
    private long nextPresence;
    private volatile boolean closed;
    private int drops;

    private static ScheduledExecutorService pool(String name) {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            // Islemci doluysa once oyun; saat gecikmesin, yoksa baglanti kopar
            t.setPriority(name.endsWith("saat") ? Thread.NORM_PRIORITY : Thread.MIN_PRIORITY + 1);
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
        this.controls = new ControlCards(rest);
        this.console = new Console(plugin);
        this.panel = new Panel(plugin, rest);
        this.bridge = new Bridge(plugin, rest, false);
        this.staffBridge = new Bridge(plugin, rest, true);
        this.alarm = new Alarm(plugin, this);
        this.reading = reads(s);
        this.desk = new Desk(this);
        this.gateway = new Gateway(rest, token, timer, () -> reading ? READ_MESSAGES : 0, this::presence, this::event, this);
    }

    void start() {
        Thread t = new Thread(gateway, "RoseAC-bot-baglanti");
        t.setDaemon(true);
        t.start();
        plugin.getLogger().info("Discord botu bağlanıyor...");
        worker.scheduleWithFixedDelay(this::tick, 1, 1, TimeUnit.SECONDS);
        console.tune(plugin.settings().console);
    }

    /** Mesajlarin icerigi gerekiyor mu. */
    private boolean reads(Settings s) {
        return s.readsMessages() || plugin.ticketRules().ready();
    }

    boolean can(long permission) {
        return (rights & 8) != 0 || (rights & permission) == permission;
    }

    /** Roller henuz okunmadiysa var sayilir. */
    boolean knowsRole(String id) {
        return roles.isEmpty() || roles.containsKey(id);
    }

    boolean same(Settings s) {
        return token.equals(s.botToken) && wantedGuild.equals(s.botGuild) && reading == reads(s) && !gateway.denied();
    }

    /** Ayarlar yenilendi, baglanti ayni: kanallar yeniden denetlenir. */
    void refresh() {
        synchronized (channels) {
            channels.clear();
        }
        bridge.forget();
        staffBridge.forget();
        console.tune(plugin.settings().console);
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
        linked = true;
        nextSetup = System.currentTimeMillis() + 20_000;
        if (resumed) {
            state = guild.isEmpty() ? State.NO_GUILD : State.READY;
            return;
        }
        JsonObject user = Json.child(ready, "user");
        name = Json.text(user, "username");
        self = Json.text(user, "id");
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
        linked = false;
        if (fatal || !why.startsWith("yeniden") && !why.startsWith("oturum")) {
            problem = why;
            // Tek seferlik kopmalar olagandir; ancak hemen geri baglanamazsa yazilir
            // Hic baglanamadiysa ilkinde soylenir, yoksa bot sessizce calismiyor gorunur
            if (fatal || ++drops == (greeted ? 2 : 1) && !closed) {
                plugin.getLogger().warning("Discord botu: " + why + (fatal ? "" : ". Yeniden denenecek; durum: /roseac discord"));
            }
        }
    }

    private void event(String type, JsonObject d) {
        if (type.equals("INTERACTION_CREATE")) {
            desk.handle(d);
        } else if (type.equals("MESSAGE_CREATE")) {
            message(d);
        }
    }

    /** Kanallara yazilan mesajlar: sohbet koprusu ve konsol kanali. */
    private void message(JsonObject m) {
        JsonObject author = Json.child(m, "author");
        if (guild.isEmpty() || !Json.text(m, "guild_id").equals(guild) || !Json.text(m, "webhook_id").isEmpty()
                || author.has("bot") && author.get("bot").getAsBoolean()) {
            return;
        }
        Settings s = plugin.settings();
        String channel = Json.text(m, "channel_id");
        JsonObject member = Json.child(m, "member");
        Tickets.Ticket t = desk.tickets.at(channel);
        if (t != null) {
            String nick = Json.text(member, "nick"), shown = Json.text(author, "global_name");
            desk.tickets.received(t, m, !nick.isEmpty() ? nick : shown.isEmpty() ? Json.text(author, "username") : shown);
            return;
        }
        boolean staff = s.staffIn && channel.equals(s.staffChannel);
        if (staff || s.chatIn && channel.equals(s.chatChannel)) {
            String nick = Json.text(member, "nick"), shown = Json.text(author, "global_name");
            (staff ? staffBridge : bridge).received(m, !nick.isEmpty() ? nick : shown.isEmpty() ? Json.text(author, "username") : shown, color(Json.list(member, "roles")));
        } else if (s.consoleWrite && channel.equals(s.consoleChannel) && !Json.text(m, "content").trim().isEmpty()) {
            desk.typed(m);
        }
    }

    /** En ustteki renkli rolun rengi. */
    private String color(JsonArray mine) {
        Role best = null;
        for (JsonElement e : mine) {
            Role r = roles.get(e.getAsString());
            if (r != null && r.color != 0 && (best == null || r.position > best.position)) {
                best = r;
            }
        }
        return best == null ? "" : String.format(Locale.ROOT, "#%06x", best.color);
    }

    /** Mesajlarda yetki alani gelmez; rollerden bulunur. */
    boolean administrator(String user, JsonArray mine) {
        if (user.equals(owner)) {
            return true;
        }
        for (JsonElement e : mine) {
            Role r = roles.get(e.getAsString());
            if (r != null && r.administrator) {
                return true;
            }
        }
        return false;
    }

    private void readRoles(String id) throws IOException {
        Http.Reply r = rest.call("GET", "/guilds/" + id, null);
        if (!r.ok()) {
            return;
        }
        owner = Json.text(r.json(), "owner_id");
        Map<String, Role> now = new LinkedHashMap<>();
        for (JsonElement e : Json.list(r.json(), "roles")) {
            JsonObject o = e.getAsJsonObject();
            Role x = new Role();
            x.color = Json.number(o, "color", 0);
            x.position = Json.number(o, "position", 0);
            try {
                x.administrator = (Long.parseUnsignedLong(Json.text(o, "permissions")) & 8) != 0;
            } catch (NumberFormatException ignored) {
                // Yetkisiz sayilir
            }
            now.put(Json.text(o, "id"), x);
        }
        roles.keySet().retainAll(now.keySet());
        roles.putAll(now);
    }

    /** Sunucuyu bulur, komutlari yukler, kanallari denetler. */
    private void setup() {
        nextSetup = System.currentTimeMillis() + 20_000;
        try {
            Http.Reply r = rest.call("GET", "/users/@me/guilds", null);
            JsonElement list = Http.parse(r.body);
            if (!r.ok() || list == null || !list.isJsonArray()) {
                unfinished("Sunucu listesi alınamadı: " + r.error());
                return;
            }
            Map<String, String> in = new LinkedHashMap<>(), granted = new LinkedHashMap<>();
            for (JsonElement e : list.getAsJsonArray()) {
                if (e.isJsonObject()) {
                    granted.put(Json.text(e.getAsJsonObject(), "id"), Json.text(e.getAsJsonObject(), "permissions"));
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
            String may = granted.get(id);
            rights = may.matches("\\d{1,19}") ? Long.parseUnsignedLong(may) : -1;
            problem = "";
            r = rest.call("PUT", "/applications/" + app + "/guilds/" + id + "/commands", Desk.commands(plugin));
            if (!r.ok()) {
                problem = r.code == 403 ? "Komutlar yüklenemedi: botu davet bağlantısıyla yeniden ekle" : "Komutlar yüklenemedi: " + r.error();
                plugin.getLogger().warning("Discord botu: " + problem);
            }
            guild = id;
            Settings s = plugin.settings();
            for (String c : s.botChannels()) {
                check(c);
            }
            if (plugin.ticketRules().ready()) {
                check(plugin.ticketRules().panel);
                check(plugin.ticketRules().log);
            }
            if (reading) {
                readRoles(id);
                nextRoles = System.currentTimeMillis() + 1_800_000L;
            }
            boolean was = state == State.READY;
            state = State.READY;
            // Kanallar ancak bagli sayilinca kullanilabilir
            appealPanel(s);
            desk.tickets.ready();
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
            unfinished(Http.why(e, !greeted));
        }
    }

    /** Kurulum yarida kaldi: birazdan yeniden denenir, nedeni bir kez yazilir. */
    private void unfinished(String why) {
        if (!why.equals(problem)) {
            plugin.getLogger().warning("Discord botu kurulamadı: " + why + ". 20 saniyede bir yeniden denenecek.");
        }
        problem = why;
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
        if (why.startsWith("HTTP 400")) {
            // Kanal degil tek ileti sorunlu (ornegin discord-gorunum.yml'de gecersiz bir ayar): kanal calismaya devam eder
            problem = "Discord bir iletiyi kabul etmedi: " + why;
            long now = System.currentTimeMillis();
            if (now > nextRefusal) {
                nextRefusal = now + 300_000L;
                plugin.getLogger().warning("Discord botu: " + problem);
            }
            return;
        }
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
        Settings s = plugin.settings();
        long p = PERMISSIONS | (s.botLinkRole.isEmpty() && !plugin.ticketRules().active ? 0 : MANAGE_ROLES) | (plugin.ticketRules().active ? TicketDesk.MANAGE_CHANNELS : 0) | ((s.chatOut || !s.staffChannel.isEmpty()) && s.chatFaces ? MANAGE_WEBHOOKS : 0);
        return app.isEmpty() ? "" : "https://discord.com/oauth2/authorize?client_id=" + app + "&scope=bot+applications.commands&permissions=" + p;
    }

    // ------------------------------------------------------------------ duzenli isler

    private void tick() {
        try {
            long now = System.currentTimeMillis();
            Settings s = plugin.settings();
            if ((state == State.NO_GUILD || state == State.CONNECTING && linked) && now > nextSetup) {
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
            if (usable(s.reportChannel)) {
                String error = controls.flush(s, false);
                if (error != null) {
                    broken(s.reportChannel, error);
                }
            }
            if (usable(s.consoleChannel) && now > nextStream) {
                String lines = console.next();
                if (lines != null) {
                    nextStream = now + 1500;
                    Http.Reply r = rest.call("POST", "/channels/" + s.consoleChannel + "/messages",
                            Json.object("content", lines, "flags", 4096, "allowed_mentions", Json.object("parse", new JsonArray())));
                    if (!r.ok()) {
                        broken(s.consoleChannel, r.error());
                    }
                }
            }
            if (usable(s.chatChannel)) {
                String error = bridge.flush(s);
                if (error != null) {
                    broken(s.chatChannel, error);
                }
            }
            if (usable(s.staffChannel)) {
                String error = staffBridge.flush(s);
                if (error != null) {
                    broken(s.staffChannel, error);
                }
            }
            if (usable(s.panelChannel)) {
                String error = panel.tick(s, false);
                if (error != null) {
                    broken(s.panelChannel, error);
                }
            }
            alarm.tick(s);
            desk.tickets.tick(now);
            if (reading && now > nextRoles) {
                nextRoles = now + 1_800_000L;
                readRoles(guild);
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
                    plugin.log().summary(86_400_000L, x -> run(() -> daily(x)));
                }
            }
        } catch (IOException e) {
            problem = "Gönderilemedi: " + e.getMessage();
        } catch (RuntimeException e) {
            plugin.error(e);
        }
    }

    private void daily(Log.Summary x) {
        plugin.bans().appeals.list("", true, 100, open -> run(() -> daily(x, open == null ? 0 : open.size())));
    }

    private void daily(Log.Summary x, int appeals) {
        JsonObject e = Desk.summary(plugin, x);
        if (appeals > 0) {
            Look.field(e, "Bekleyen itiraz", "\u2696\uFE0F " + appeals + " (`/itirazlar`)");
        }
        if (!desk.tickets.all().isEmpty()) {
            Look.field(e, "Açık destek talebi", "\uD83C\uDFAB " + desk.tickets.all().size() + " (`/destek liste`)");
        }
        if (plugin.vpn().stopped.get() > 0) {
            Look.field(e, "Bu açılışta VPN engeli", String.valueOf(plugin.vpn().stopped.get()));
        }
        byte[] png = Chart.png(plugin.stats().last(1440), 1440);
        if (png != null) {
            e.add("image", Json.object("url", "attachment://grafik.png"));
        }
        post(plugin.settings().botAlertChannel, Look.message(e), png == null ? null : new Http.Attachment("grafik.png", png));
    }

    /** Oyun sohbetinden Discord'a. */
    void chat(String player, String uuid, String text) {
        Settings s = plugin.settings();
        if (s.chatOut && state != State.FAILED) {
            bridge.say(player, uuid, text);
        }
    }

    /** Yetkili sohbetinden Discord'a. */
    void staff(String player, String uuid, String text) {
        if (!plugin.settings().staffChannel.isEmpty() && state != State.FAILED) {
            staffBridge.say(player, uuid, text);
        }
    }

    private String status() {
        return Look.cut(plugin.settings().botStatus.replace("{oyuncu}", String.valueOf(plugin.vanish().visible(plugin.all().size())))
                .replace("{tps}", String.format(Locale.ROOT, "%.0f", plugin.health().tps())).replace("{uyari}", String.valueOf(plugin.violations().total.get())), 120);
    }

    private JsonObject presence() {
        String text = status();
        JsonArray acts = text.trim().isEmpty() || text.equals("null") ? new JsonArray() : Json.array(Json.object("name", Look.name(), "type", 4, "state", text));
        return Json.object("since", null, "activities", acts, "status", "online", "afk", false);
    }

    // ------------------------------------------------------------------ gonderme

    /** Uyari ya da ceza kanalina ileti; yalniz arka plan is parcaciginda cagrilir. */
    void post(boolean punish, JsonObject message) {
        Settings s = plugin.settings();
        post(punish ? s.botPunishChannel : s.botAlertChannel, message, null);
    }

    /** @return iletinin numarasi; gonderilemediyse bos */
    String post(String channel, JsonObject message, Http.Attachment file) {
        if (!usable(channel)) {
            return "";
        }
        try {
            Http.Reply r = rest.call("POST", "/channels/" + channel + "/messages", message, file);
            if (r.code == 403 && file != null) {
                // Dosya ekleme izni yok: resimsiz gider
                for (JsonElement e : Json.list(message, "embeds")) {
                    e.getAsJsonObject().remove("image");
                }
                r = rest.call("POST", "/channels/" + channel + "/messages", message);
            }
            if (r.ok()) {
                return Json.text(r.json(), "id");
            }
            broken(channel, r.error());
        } catch (IOException e) {
            problem = "Gönderilemedi: " + e.getMessage();
        }
        return "";
    }

    /** Oyuncunun rapor karti; arka planda cagrilir. Yeni raporda eskisi silinip alta yenisi gelir ki gorulsun. */
    void report(Suspect p, Reports.Card c, boolean fresh) {
        Settings s = plugin.settings();
        JsonObject m = Desk.report(s, p, c.by);
        if (!fresh && edit(c.message, m)) {
            return;
        }
        String old = c.message, id = post(s.reportChannel, m, null);
        if (id.isEmpty()) {
            return;
        }
        plugin.reports().placed(c, s.reportChannel + "/" + id);
        String[] at = old.split("/");
        if (at.length == 2) {
            try {
                rest.call("DELETE", "/channels/" + at[0] + "/messages/" + at[1], null);
            } catch (IOException e) {
                problem = "Silinemedi: " + e.getMessage();
            }
        }
    }

    void closed(Reports.Card c, JsonObject m) {
        edit(c.message, m);
    }

    /** Kisiye ozel mesaj. @return ulasti mi; kisi ozel mesajlarini kapatmis olabilir */
    /** Kisinin ozel mesaj kanali; acilamazsa bos. */
    String room(String user) throws IOException {
        Http.Reply r = rest.call("POST", "/users/@me/channels", Json.object("recipient_id", user));
        return r.ok() ? Json.text(r.json(), "id") : "";
    }

    boolean whisper(String user, JsonObject message) {
        return whisper(user, message, null);
    }

    boolean whisper(String user, JsonObject message, Http.Attachment file) {
        try {
            String room = room(user);
            return !room.isEmpty() && rest.call("POST", "/channels/" + room + "/messages", message, file).ok();
        } catch (IOException e) {
            problem = "Özel mesaj gönderilemedi: " + e.getMessage();
            return false;
        }
    }

    AppealDesk appeals() {
        return desk.appeals;
    }

    TicketDesk tickets() {
        return desk.tickets;
    }

    VpnDesk vpn() {
        return desk.vpn;
    }

    /** Itiraz dugmesinin durdugu ileti: varsa yerinde yenilenir. */
    private void appealPanel(Settings s) throws IOException {
        if (!s.appeals || !usable(s.appealRoom) || plugin.staff().foreign()) {
            return;
        }
        String key = "itiraz." + s.appealRoom, id = plugin.state().text(key);
        JsonObject m = desk.appeals.panel();
        if (!id.isEmpty()) {
            Http.Reply r = rest.call("PATCH", "/channels/" + s.appealRoom + "/messages/" + id, m);
            if (r.code != 404) {
                return;
            }
        }
        String now = post(s.appealRoom, m, null);
        if (!now.isEmpty()) {
            plugin.state().set(key, now);
        }
    }

    /** /yonet bot: her sey yolunda mi, degilse ne yapilmali. */
    JsonObject health() {
        Settings s = plugin.settings();
        List<String> bad = problems();
        Map<String, String> uses = new LinkedHashMap<>();
        uses.put("Uyarılar", s.botAlertChannel);
        uses.put("Cezalar", s.botPunishChannel);
        uses.put("Banlar", s.banPosts ? s.banChannel : "");
        uses.put("Muteler", s.mutePosts ? s.muteChannel : "");
        uses.put("Raporlar", s.reports ? s.reportChannel : "");
        uses.put("Ban itirazları", s.appeals ? s.appealChannel : "");
        uses.put("İtiraz düğmesi", s.appeals ? s.appealRoom : "");
        uses.put("Destek listesi", plugin.ticketRules().ready() ? plugin.ticketRules().panel : "");
        uses.put("Destek kayıtları", plugin.ticketRules().ready() ? plugin.ticketRules().log : "");
        uses.put("Sohbet", s.chatChannel);
        uses.put("Yetkili sohbeti", s.staffChannel);
        uses.put("Panel", s.panelChannel);
        uses.put("Konsol", s.consoleChannel);
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : uses.entrySet()) {
            String c = e.getValue().isEmpty() ? null : channel(e.getValue());
            if (c != null && c.startsWith("!")) {
                bad.add(e.getKey() + ": " + c.substring(1));
            }
            b.append(e.getValue().isEmpty() ? "\u25AB\uFE0F " : c == null ? "\u23F3 " : c.startsWith("!") ? "\u274C " : "\u2705 ").append(e.getKey())
                    .append(e.getValue().isEmpty() ? ": ayarlı değil" : ": <#" + e.getValue() + ">").append('\n');
        }
        JsonObject o = Look.embed("\uD83E\uDE7A Bot durumu: " + (bad.isEmpty() ? "her şey yolunda" : bad.size() + " sorun"), b.toString(), bad.isEmpty() ? Look.GREEN : Look.AMBER);
        Look.field(o, "Gecikme", gateway.ping < 0 ? "ölçülüyor" : gateway.ping + " ms");
        Look.field(o, "Bağlantı", "<t:" + gateway.since / 1000 + ":R>");
        Look.field(o, "Kopma", gateway.drops + " kez");
        Look.field(o, "Eşlenen hesap", links == null ? "kapalı" : String.valueOf(links.size()));
        if (!bad.isEmpty()) {
            Look.wide(o, "Sorunlar", Look.plain(String.join("\u0001", bad)).replace("\u0001", "\n"));
        }
        Look.footer(o, "Kanal izinleri düzelince en geç 5 dakikada kendiliğinden düzelir");
        return o;
    }

    /** @return ileti yerinde mi */
    boolean edit(String message, JsonObject m) {
        String[] at = message.split("/");
        if (at.length != 2) {
            return false;
        }
        try {
            return rest.call("PATCH", "/channels/" + at[0] + "/messages/" + at[1], m).code != 404;
        } catch (IOException e) {
            problem = "Gönderilemedi: " + e.getMessage();
            return true;
        }
    }

    void say(boolean punish, String title, String text, int color) {
        JsonObject e = Look.card("sunucu", title, text, color);
        Look.time(e, System.currentTimeMillis());
        post(punish, Look.message(e));
    }

    void punishment(Violations.Record r, String kind, String reason, boolean ban) {
        cards.note(r.player, "\u26A0\uFE0F Ceza: **" + Look.plain(kind) + "** (" + Look.plain(r.check) + ")", true);
        run(() -> {
            Settings s = plugin.settings();
            JsonObject e = Look.card("ceza", (ban ? "\uD83D\uDD28 " : "\uD83D\uDC62 ") + Look.plain(r.player) + ": " + Look.plain(kind), "", Look.RED);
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
        out.addAll(desk.tickets.problems());
        if (reading && gateway.denied()) {
            out.add("Discord mesajları okunamıyor: discord.com/developers/applications > botun > Bot > Message Content Intent aç, sonra /roseac yenile");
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
        console.tune(false);
        if (state == State.READY) {
            run(() -> {
                try {
                    if (usable(plugin.settings().botAlertChannel)) {
                        cards.flush(plugin.settings(), true);
                    }
                    if (usable(plugin.settings().reportChannel)) {
                        controls.flush(plugin.settings(), true);
                    }
                } catch (IOException ignored) {
                    // Kapanirken beklenmez
                }
                if (stopping) {
                    try {
                        if (usable(plugin.settings().panelChannel)) {
                            panel.send(plugin.settings(), panel.embed(false));
                        }
                    } catch (IOException ignored) {
                        // Kapanirken beklenmez
                    }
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
