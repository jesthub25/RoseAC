package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.bukkit.ChatColor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.config.TicketRules;
import org.jestron.roseac.control.Session;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Mutes;
import org.jestron.roseac.violation.ReportTable.Suspect;
import org.jestron.roseac.violation.Tickets;
import org.jestron.roseac.violation.Violations;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Discord'un tek kapisi: bot ve webhook. Botun kanali calisiyorsa kayitlar oraya, bot yoksa ya da yazamiyorsa webhook'a gider;
 * ayni kayit iki kez dusmez.
 */
public final class Discord {

    private final RoseAC plugin;
    private final Webhook webhook;
    private final Links links;
    private volatile Bot bot;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "RoseAC-webhook");
        t.setDaemon(true);
        return t;
    });

    public Discord(RoseAC plugin) {
        this.plugin = plugin;
        this.webhook = new Webhook(plugin);
        Links l;
        File f = new File(plugin.getDataFolder(), "discord-hesaplar.yml");
        try {
            l = new Links(f);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().warning("discord-hesaplar.yml okunamadı, eşlemeler geçici olarak kapalı: " + e.getMessage());
            l = null;
        }
        this.links = l;
        Look.brand(plugin.settings(), plugin.skin());
        worker.scheduleWithFixedDelay(webhook::flush, 3, 3, TimeUnit.SECONDS);
    }

    /** Eklentinin ve sunucunun acilisi bittikten sonra: bot yuklenmeyi yavaslatmaz, hazir olmayan parcaya dokunmaz. */
    public void start() {
        if (bot == null) {
            connect(true);
        }
    }

    private void connect(boolean starting) {
        Settings s = plugin.settings();
        if (!s.botToken.isEmpty()) {
            bot = new Bot(plugin, s, links, starting);
            bot.start();
        }
    }

    /** Ayarlar yenilendi. Belirtec ve sunucu ayniysa bot kopmadan devam eder. */
    public void reload() {
        Look.brand(plugin.settings(), plugin.skin());
        Bot old = bot;
        if (old != null && old.same(plugin.settings()) && old.state != Bot.State.FAILED) {
            old.refresh();
            return;
        }
        bot = null;
        connect(false);
        if (old != null) {
            Thread t = new Thread(() -> old.close(false), "RoseAC-bot-kapanis");
            t.start();
        }
    }

    // ------------------------------------------------------------------ kayitlar

    /** @param count bu bildirimde toplanan isaret sayisi */
    public void violation(Violations.Record r, int count) {
        Settings s = plugin.settings();
        if (!s.discordAlerts || r.vl < s.discordMinVl) {
            return;
        }
        Bot b = bot;
        if (b != null && b.usable(s.botAlertChannel)) {
            b.cards.violation(r, count);
        } else {
            webhook.violation(r);
        }
    }

    /** @param ban affetme dugmesi olsun mu */
    public void punishment(Violations.Record r, String kind, String reason, boolean ban) {
        Settings s = plugin.settings();
        if (!s.discordPunishments) {
            return;
        }
        Bot b = bot;
        if (b != null && b.usable(s.botPunishChannel)) {
            b.punishment(r, kind, reason, ban);
        } else {
            webhook.punishment(r, kind, reason);
        }
    }

    /**
     * Verilen yasak: nereden verilirse verilsin buradan gecer.
     *
     * @param r otomatik yasakta yakalandigi an; yoksa null
     */
    public void ban(Ban ban, Violations.Record r) {
        Settings s = plugin.settings();
        Bot b = bot;
        if (b != null && !ban.name.isEmpty()) {
            b.cards.note(ban.name, "\uD83D\uDD28 Yasaklandı: **" + Look.plain(ban.reason) + "** (" + Look.plain(ban.by) + ")", true);
        }
        if (!s.banPosts || !s.banGiven) {
            return;
        }
        Runnable post = () -> bans(BanCards.given(plugin.settings(), ban, r), Look.row(Look.button(Look.GRAY_BUTTON, "Yasak geçmişi", "\uD83D\uDCDC", "yasak|" + ban.name + "|bilgi"),
                Look.button(Look.GREEN_BUTTON, "Affet", "\uD83D\uDD4A\uFE0F", "af|" + (ban.address() && ban.number() != 0 ? "#" + ban.number() : ban.name))), ban, s.banPing);
        if (ban.number() == 0 && plugin.isEnabled() && !plugin.staff().foreign()) {
            // Numarasi veritabanina yazilinca belli olur
            worker.schedule(post, 700, TimeUnit.MILLISECONDS);
        } else {
            post.run();
        }
    }

    /** @param expired suresi doldu; degilse biri kaldirdi */
    public void unban(Ban ban, boolean expired) {
        end(ban, expired ? "Süresi doldu" : "Yasağı kaldıran: " + ban.removedBy, false);
        Settings s = plugin.settings();
        Bot b = bot;
        if (b != null && !ban.name.isEmpty()) {
            b.cards.note(ban.name, expired ? "\u23F3 Yasağının süresi doldu" : "\uD83D\uDD4A\uFE0F Affedildi: " + Look.plain(ban.removedBy), true);
        }
        if (s.banPosts && (expired ? s.banExpired : s.banLifted)) {
            bans(BanCards.lifted(s, ban, expired), Look.row(Look.button(Look.GRAY_BUTTON, "Yasak geçmişi", "\uD83D\uDCDC", "yasak|" + ban.name + "|bilgi")), ban, "");
        }
    }

    /** Kendi webhook'u varsa oraya, kendi kanali varsa oraya; ikisi de yoksa cezalarin gittigi yere. */
    private void bans(JsonObject embed, JsonObject buttons, Ban ban, String ping) {
        Settings s = plugin.settings();
        Bot b = bot;
        boolean hook = !s.banWebhook.isEmpty();
        if (hook) {
            webhook.ban(embed);
        }
        if (b != null && b.usable(s.banChannel) && (!hook || s.banChannelOwn)) {
            JsonObject m = !s.botButtons || ban.name.isEmpty() ? Look.message(embed) : Look.message(embed, buttons);
            if (!ping.isEmpty()) {
                m.addProperty("content", ping);
                m.add("allowed_mentions", Json.object("parse", Json.array("everyone", "roles")));
            }
            b.run(() -> b.post(s.banChannel, m, null));
        } else if (!hook) {
            webhook.ban(embed);
        }
    }

    /** Verilen susturma; numarasi veritabanina yazilinca belli olur. */
    public void mute(Ban b) {
        Settings s = plugin.settings();
        Bot x = bot;
        if (x != null) {
            x.cards.note(b.name, "\uD83D\uDD07 Susturuldu: **" + Look.plain(b.reason) + "** (" + Look.plain(b.by) + ")", true);
        }
        if (!s.mutePosts || !s.muteAuto && b.source.equals(Mutes.FILTER)) {
            return;
        }
        Runnable post = () -> mutes(MuteCards.given(plugin.settings(), b), Look.row(Look.button(Look.GRAY_BUTTON, "Geçmiş", "\uD83D\uDCDC", "mute|" + b.name + "|bilgi"),
                Look.button(Look.GREEN_BUTTON, "Susturmayı kaldır", "\uD83D\uDD0A", "unmute|" + b.name)), b);
        if (plugin.isEnabled()) {
            worker.schedule(post, 700, TimeUnit.MILLISECONDS);
        } else {
            post.run();
        }
    }

    /** @param expired suresi doldu; degilse biri kaldirdi */
    public void unmute(Ban b, boolean expired) {
        Settings s = plugin.settings();
        if (s.mutePosts && (expired ? s.muteExpired : s.muteLifted)) {
            mutes(MuteCards.lifted(s, b, expired), Look.row(Look.button(Look.GRAY_BUTTON, "Geçmiş", "\uD83D\uDCDC", "mute|" + b.name + "|bilgi")), b);
        }
    }

    /** Kendi webhook'u ya da kanali varsa oraya; yoksa banlarin gittigi yere. */
    private void mutes(JsonObject embed, JsonObject buttons, Ban b) {
        Settings s = plugin.settings();
        Bot x = bot;
        boolean own = !s.muteChannel.isEmpty() && x != null && x.usable(s.muteChannel);
        if (own) {
            JsonObject m = s.botButtons ? Look.message(embed, buttons) : Look.message(embed);
            x.run(() -> x.post(s.muteChannel, m, null));
        }
        if (!s.muteWebhook.isEmpty()) {
            webhook.mute(embed);
        } else if (!own) {
            bans(embed, buttons, b, "");
        }
    }

    /** VPN ile girmeye calisan. */
    public void vpn(Vpn.Catch c) {
        Bot b = bot;
        if (b != null) {
            warn(b.vpn().card(plugin.settings(), c), VpnDesk.buttons(c));
        } else {
            JsonObject e = Look.card("vpn", (c.stopped ? "\u26D4 VPN ile giremedi: " : "\uD83D\uDEF0\uFE0F VPN ile girdi: ") + Look.plain(c.name), "", c.stopped ? Look.RED : Look.AMBER);
            Look.field(e, "Tür", ChatColor.stripColor(plugin.vpn().kind(c.kind)));
            Look.field(e, "Sağlayıcı", Look.plain(c.provider.isEmpty() ? "?" : c.provider));
            Look.field(e, "Ülke", VpnDesk.flag(c.country));
            Look.time(e, c.time);
            webhook.text(false, e);
        }
    }

    /** Ban ekraninda itiraz kodu yazilsin mi: bot calisiyor ve banlar RoseAC'de tutuluyor. */
    public boolean appealing() {
        Bot b = bot;
        return b != null && plugin.settings().appeals && b.state != Bot.State.FAILED && !b.guild.isEmpty() && !plugin.staff().foreign();
    }

    // ------------------------------------------------------------------ destek talepleri

    /** Oyundan talep acilabiliyor mu. */
    public boolean helping() {
        Bot b = bot;
        return b != null && b.tickets().working();
    }

    /** Acik talepler, eskiden yeniye. */
    public List<Tickets.Ticket> tickets() {
        Bot b = bot;
        return b == null ? new ArrayList<>() : b.tickets().all();
    }

    /** @param result sonucun adi (messages.yml destek.sonuc) ve beklenecek saniye; arka planda gelir */
    public void ticket(Tickets.Ticket t, TicketRules.Topic topic, BiConsumer<String, Long> result) {
        Bot b = bot;
        if (b == null) {
            result.accept("kapali", 0L);
        } else {
            b.tickets().fromGame(t, topic, o -> result.accept(o.why.name().toLowerCase(Locale.ENGLISH), o.seconds));
        }
    }

    public void ticketSay(Tickets.Ticket t, String name, boolean staff, String text, Consumer<Boolean> result) {
        Bot b = bot;
        if (b == null) {
            result.accept(false);
        } else {
            b.tickets().say(t, name, staff, text, result);
        }
    }

    public void ticketClose(Tickets.Ticket t, String by, String reason, Consumer<Boolean> result) {
        Bot b = bot;
        if (b == null) {
            result.accept(false);
        } else {
            b.tickets().close(t, by, reason, result);
        }
    }

    public void ticketClaim(Tickets.Ticket t, String name) {
        Bot b = bot;
        if (b != null) {
            b.tickets().claim(t, name);
        }
    }

    public void ticketVerified(Tickets.Ticket t) {
        Bot b = bot;
        if (b != null) {
            b.tickets().verified(t);
        }
    }

    /** Ban yenisiyle degisti ya da baska sunucudan kaldirildi. */
    public void banGone(Ban b, String how) {
        end(b, how, how.startsWith("Yerine"));
    }

    private void end(Ban b, String how, boolean replaced) {
        Bot x = bot;
        if (x != null && b.number() != 0 && plugin.settings().appeals) {
            x.appeals().ended(b, how, replaced);
        }
    }

    /** Kesin olmayan belirtiler birikti: hile kontrolu onerisi. */
    public void suggest(String name, String uuid, List<String> signs) {
        JsonObject e = Look.card("oneri", "\uD83D\uDD0E Kontrol önerisi: " + Look.plain(name), "Tek başına kesin olmayan " + signs.size() + " ayrı belirti birikti:\n**" + Look.plain(String.join(", ", signs)) + "**", Look.AMBER);
        Look.head(e, plugin.settings(), name, uuid);
        Look.time(e, System.currentTimeMillis());
        warn(e, Look.row(Look.button(Look.RED_BUTTON, "Kontrole al", "\uD83D\uDD0E", "kontrol|" + name + "|baslat"), Look.button(Look.GRAY_BUTTON, "Profil", "\uD83D\uDC64", "profil|" + name),
                Look.button(Look.GRAY_BUTTON, "Geçmiş", "\uD83D\uDCDC", "gecmis|" + name)));
    }

    /** Savasirken oyundan cikti. */
    public void fled(String name, String uuid, String foe, String where, int count, long memory, boolean killed) {
        warn(FightDesk.card(plugin.settings(), name, uuid, foe, where, count, memory, killed), Look.row(Look.button(Look.GRAY_BUTTON, "Profil", "\uD83D\uDC64", "profil|" + name),
                Look.button(Look.GRAY_BUTTON, "Dosya", "\uD83D\uDDC2\uFE0F", "dosya|" + name)));
    }

    /** Yetkili belli surede yapabilecegi ceza sayisini doldurdu. @param last son ceza verdikleri */
    public void limit(String staff, String what, int count, String span, List<String> last) {
        JsonObject e = Look.card("yetki-siniri", "\u26D4 Yetki sınırı: " + Look.plain(staff), "Son **" + span + "** içinde **" + count + " " + what + "** yaptı, yenisi durduruldu. Yetkisini kötüye kullanıyor ya da hesabı çalınmış olabilir.", Look.RED);
        if (!last.isEmpty()) {
            Look.wide(e, "Son işlemleri", Look.plain(String.join(", ", last)));
        }
        Look.time(e, System.currentTimeMillis());
        warn(e, Look.row(Look.button(Look.GRAY_BUTTON, "Sınırı sıfırla", "\uD83D\uDD04", "sinir|" + staff.replace("|", ""))));
    }

    /** Yasakli bir oyuncuyla ayni adresten baska hesap girdi. */
    public void neighbour(String name, Ban banned, boolean stopped) {
        JsonObject e = Look.card("yan-hesap", "\uD83D\uDC65 Yan hesap olabilir: " + Look.plain(name), "Yasaklı **" + Look.plain(banned.name) + "** ile aynı internet adresinden "
                + (stopped ? "girmeye çalıştı, engellendi." : "girdi. Aynı evdeki ya da aynı kafedeki biri de olabilir."), Look.AMBER);
        Look.field(e, "Yasağın sebebi", Look.plain(banned.reason));
        Look.time(e, System.currentTimeMillis());
        warn(e, Look.suspectButtons(name));
    }

    /** Oyuncunun sohbet mesaji. */
    public void chat(Player p, String text) {
        Bot b = bot;
        if (b != null && plugin.settings().chatOut) {
            b.chat(p.getName(), p.getUniqueId().toString(), Bridge.escape(ChatColor.stripColor(text)));
        }
    }

    /** Yetkili sohbetine yazilan. @param p konsoldan yazildiysa null */
    public void staff(Player p, String name, String text) {
        Bot b = bot;
        if (b != null) {
            b.staff(p == null ? "" : name, p == null ? "" : p.getUniqueId().toString(), p == null ? "**" + Look.plain(name) + "**: " + Bridge.escape(text) : Bridge.escape(text));
        }
    }

    /** Giris, cikis, olum. */
    public void system(Player p, String text) {
        Bot b = bot;
        if (b != null && plugin.settings().chatOut && !Panel.hidden(p)) {
            b.chat("", "", Bridge.escape(text));
        }
    }

    /** @param fresh yeni rapor: kart en alta yeniden gonderilir; degilse yerinde guncellenir */
    public void report(Suspect p, Reports.Card c, boolean fresh) {
        Settings s = plugin.settings();
        Bot b = bot;
        if (b != null && b.usable(s.reportChannel)) {
            b.run(() -> b.report(p, c, fresh));
        } else if (fresh) {
            webhook.text(false, Desk.report(s, p, "").getAsJsonArray("embeds").get(0).getAsJsonObject());
        }
    }

    /** Oyuncunun raporlari kapandi. @param c karti yoksa null */
    public void closed(Suspect p, Reports.Card c, Reports.End end, String by) {
        Bot b = bot;
        if (b != null && c != null && !c.message.isEmpty() && b.usable(plugin.settings().reportChannel)) {
            b.run(() -> b.closed(c, Desk.closed(plugin.settings(), p, end, by)));
        }
    }

    /** Rapor kanalina yazilabiliyor mu: Discord'dan yurutulen kontrol buradan izlenir. */
    boolean reportsReady() {
        Bot b = bot;
        return b != null && b.usable(plugin.settings().reportChannel);
    }

    /** Hile kontrolunun kartini yeniler. @param edge basladi ya da bitti; bot yoksa webhook yalniz bunlari alir */
    public void control(Session c, boolean edge) {
        Bot b = bot;
        if (b != null && !plugin.settings().reportChannel.isEmpty()) {
            // Bot o an kopuksa kart baglaninca guncellenir
            b.controls.changed(c);
        }
        if (edge && !reportsReady()) {
            webhook.text(false, ControlCards.embed(plugin.settings(), c));
        }
    }

    /** Discord'dan yurutulen kontrolde oyuncunun yazdigi; kod gizlenmis olmali. */
    public void controlChat(Session c, String text) {
        Bot b = bot;
        if (b != null) {
            b.controls.chat(c, text);
        }
    }

    /** Discord'daki yetkiliyi etiketler. @param code kodu gosterme dugmesi olsun */
    public void controlPing(Session c, String text, boolean code) {
        Bot b = bot;
        if (b != null) {
            b.controls.ping(c, text, code);
        }
    }

    /** OP listesi degisti. */
    public void op(String player, boolean given, String how) {
        JsonObject e = Look.card("op", (given ? "\uD83D\uDEA8 OP verildi: " : "OP alındı: ") + Look.plain(player), Look.plain(how), given ? Look.RED : Look.GRAY);
        Look.time(e, System.currentTimeMillis());
        warn(e, given ? Look.row(Look.button(Look.RED_BUTTON, "OP'u geri al", "\u21A9\uFE0F", "opal|" + player)) : null);
    }

    /** Kisa surede cok sayida yeni hesap girdi. */
    public void flood(int count) {
        JsonObject e = Look.card("saldiri", "\uD83D\uDEA8 Giriş saldırısı olabilir", "Son 10 saniyede **" + count + "** hiç oynamamış hesap girmeye çalıştı.", Look.RED);
        Look.time(e, System.currentTimeMillis());
        warn(e, Look.row(Look.button(Look.RED_BUTTON, "Yeni hesapları 10 dk durdur", "\u26D4", "yenihesap|-|10m"), Look.button(Look.GRAY_BUTTON, "Serbest bırak", "\u2705", "yenihesap|-|0")));
    }

    private void warn(JsonObject embed, JsonObject buttons) {
        Bot b = bot;
        if (b != null && b.usable(plugin.settings().botAlertChannel)) {
            b.run(() -> b.post(false, buttons == null || !plugin.settings().botButtons ? Look.message(embed) : Look.message(embed, buttons)));
        } else {
            webhook.text(false, embed);
        }
    }

    /** Oyuncunun acik uyari kartina not dusurur. */
    public void note(String player, String text) {
        Bot b = bot;
        if (b != null) {
            b.cards.note(player, Look.plain(text), false);
        }
    }

    // ------------------------------------------------------------------ durum ve hesaplar

    public boolean enabled() {
        return plugin.settings().discord || !plugin.settings().banWebhook.isEmpty() || bot != null;
    }

    /** Ayarli kanallara deneme iletisi gonderir. */
    public boolean test() {
        Settings s = plugin.settings();
        Bot b = bot;
        boolean sent = false;
        for (int i = 0; i < 2; i++) {
            boolean punish = i == 1;
            String text = punish ? "Atılma ve ban kayıtları bu kanala gelecek." : "Uyarılar bu kanala gelecek.";
            String channel = punish ? s.botPunishChannel : s.botAlertChannel;
            if (b != null && b.usable(channel)) {
                b.run(() -> b.say(punish, "Deneme", text, Look.GREEN));
                sent = true;
            } else if (s.discord && !(punish ? s.punishWebhook : s.alertWebhook).isEmpty()) {
                webhook.text(punish, Look.embed("Deneme", text, Look.GREEN));
                sent = true;
            }
        }
        JsonObject ban = Look.embed("Deneme", "Banlar ve aflar bu kanala gelecek.", Look.GREEN);
        if (s.banPosts && !s.banWebhook.isEmpty()) {
            webhook.ban(ban);
            sent = true;
        }
        if (s.banPosts && s.banChannelOwn && b != null && b.usable(s.banChannel)) {
            b.run(() -> b.post(s.banChannel, Look.message(ban), null));
            sent = true;
        }
        return sent;
    }

    private String text(String key, Object... args) {
        return plugin.messages().text("discord." + key, args);
    }

    /** Tek satirlik ozet: menu ve /roseac hakkinda icin. */
    public String summary() {
        Bot b = bot;
        if (b == null) {
            return plugin.settings().discord ? webhook.problem.isEmpty() ? text("webhook-acik") : text("hata", "hata", webhook.problem) : text("kapali");
        }
        switch (b.state) {
            case READY:
                return text("bagli", "bot", b.name, "sunucu", b.guildName);
            case NO_GUILD:
                return b.problem.isEmpty() ? text("sunucu-yok") : text("hata", "hata", b.problem);
            case FAILED:
                return text("hata", "hata", b.problem);
            default:
                return b.problem.isEmpty() ? text("baglaniyor") : text("hata", "hata", b.problem);
        }
    }

    /** /roseac discord satirlari. */
    public List<String> status() {
        Settings s = plugin.settings();
        List<String> out = new ArrayList<>();
        out.add(text("baslik"));
        out.add(text("satir", "ad", "Webhook", "durum", !s.discord ? text("kapali") : webhook.problem.isEmpty() ? text("webhook-acik") : text("hata", "hata", webhook.problem)));
        out.add(text("satir", "ad", "Ban webhook'u", "durum", !s.banPosts ? text("kapali") : s.banWebhook.isEmpty() ? text("ban-ortak") : webhook.problem.isEmpty() ? text("webhook-acik") : text("hata", "hata", webhook.problem)));
        out.add(text("satir", "ad", "Bot", "durum", bot == null ? text("kapali") : summary()));
        Bot b = bot;
        if (b != null) {
            out.add(text("satir", "ad", "Uyarı kanalı", "durum", channel(b, s.botAlertChannel)));
            if (!s.botPunishChannel.equals(s.botAlertChannel)) {
                out.add(text("satir", "ad", "Ceza kanalı", "durum", channel(b, s.botPunishChannel)));
            }
            if (s.banPosts && s.banChannelOwn) {
                out.add(text("satir", "ad", "Ban kanalı", "durum", channel(b, s.banChannel)));
            }
            if (s.reports && !s.reportChannel.equals(s.botAlertChannel)) {
                out.add(text("satir", "ad", "Rapor kanalı", "durum", channel(b, s.reportChannel)));
            }
            if (s.appeals && !s.appealChannel.equals(s.banChannel)) {
                out.add(text("satir", "ad", "Ban itirazı", "durum", channel(b, s.appealChannel)));
            }
            out.add(text("satir", "ad", "Destek talebi", "durum", !plugin.ticketRules().ready() ? text("kapali") : channel(b, plugin.ticketRules().panel)));
            out.add(text("satir", "ad", "Sohbet", "durum", s.chatChannel.isEmpty() ? text("kapali") : channel(b, s.chatChannel)));
            out.add(text("satir", "ad", "Yetkili sohbeti", "durum", s.staffChannel.isEmpty() ? text("kapali") : channel(b, s.staffChannel)));
            out.add(text("satir", "ad", "Panel", "durum", s.panelChannel.isEmpty() ? text("kapali") : channel(b, s.panelChannel)));
            out.add(text("satir", "ad", "Konsol", "durum", !s.console ? text("kapali") : s.consoleChannel.isEmpty() ? text("webhook-acik") : channel(b, s.consoleChannel)));
            out.add(text("satir", "ad", "Eşlenen hesap", "durum", links == null ? text("kapali") : "\u00a7f" + links.size()));
            if (b.state == Bot.State.READY) {
                for (String p : b.problems()) {
                    out.add(text("satir", "ad", "Sorun", "durum", text("hata", "hata", p)));
                }
            }
        }
        return out;
    }

    private String channel(Bot b, String id) {
        if (id.isEmpty()) {
            return text("hata", "hata", "config.yml'de discord.bot.kanal boş");
        }
        String c = b.channel(id);
        return c == null ? text("baglaniyor") : c.startsWith("!") ? text("hata", "hata", c.substring(1)) : text("kanal-iyi", "kanal", c);
    }

    /** Botu Discord sunucusuna ekleme baglantisi; bot baglanmadiysa bos. */
    public String invite() {
        Bot b = bot;
        return b == null ? "" : b.invite();
    }

    /** @return hesap esleme kodu; bot bagli degilse null */
    public String code(UUID player, String name) {
        Bot b = bot;
        return b == null || b.state != Bot.State.READY || links == null ? null : links.code(player, name);
    }

    /** @return kaldirildi mi */
    public boolean unlink(UUID player) throws IOException {
        Links.Link l = links == null ? null : links.remove(player);
        Bot b = bot;
        if (l != null && b != null) {
            b.role(l.discord, false);
        }
        return l != null;
    }

    public void close() {
        Bot b = bot;
        if (b != null) {
            b.close(true);
        }
        worker.execute(webhook::flush);
        worker.shutdown();
        try {
            if (!worker.awaitTermination(4, TimeUnit.SECONDS)) {
                worker.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
