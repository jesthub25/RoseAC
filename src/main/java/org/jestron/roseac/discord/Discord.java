package org.jestron.roseac.discord;

import org.bukkit.configuration.InvalidConfigurationException;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Violations;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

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
        worker.scheduleWithFixedDelay(webhook::flush, 3, 3, TimeUnit.SECONDS);
        connect(true);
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

    /** Oyuncunun acik uyari kartina not dusurur. */
    public void note(String player, String text) {
        Bot b = bot;
        if (b != null) {
            b.cards.note(player, Look.plain(text), false);
        }
    }

    // ------------------------------------------------------------------ durum ve hesaplar

    public boolean enabled() {
        return plugin.settings().discord || bot != null;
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
        out.add(text("satir", "ad", "Bot", "durum", bot == null ? text("kapali") : summary()));
        Bot b = bot;
        if (b != null) {
            out.add(text("satir", "ad", "Uyarı kanalı", "durum", channel(b, s.botAlertChannel)));
            if (!s.botPunishChannel.equals(s.botAlertChannel)) {
                out.add(text("satir", "ad", "Ceza kanalı", "durum", channel(b, s.botPunishChannel)));
            }
            out.add(text("satir", "ad", "Eşlenen hesap", "durum", links == null ? text("kapali") : "\u00a7f" + links.size()));
            if (b.state == Bot.State.READY && !b.problem.isEmpty()) {
                out.add(text("satir", "ad", "Sorun", "durum", text("hata", "hata", b.problem)));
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
