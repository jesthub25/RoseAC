package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.Plugin;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.control.Session;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.ReportTable;
import org.jestron.roseac.violation.ReportTable.Suspect;
import org.jestron.roseac.violation.Staff;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Sunucu yonetimi islemleri: konsol, raporlar, sicil, envanter, bakim, kapatma, beyaz liste, grafik. */
final class ServerDesk {

    /** Onaylaninca yapilacak is. */
    interface Job {
        void run(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException;
    }

    private static final class Pending {
        String user;
        long until;
        Job job;
    }

    private static final int PAGE = 15;

    private final Bot bot;
    private final RoseAC plugin;
    private final Desk desk;
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    ServerDesk(Bot bot, Desk desk) {
        this.bot = bot;
        this.plugin = bot.plugin;
        this.desk = desk;
    }

    // ------------------------------------------------------------------ onay

    private void ask(Answer a, Desk.Who who, String title, String text, Job job) throws IOException {
        long now = System.currentTimeMillis();
        pending.values().removeIf(p -> p.until < now);
        Pending p = new Pending();
        p.user = who.id;
        p.until = now + 60_000L;
        p.job = job;
        String key = UUID.randomUUID().toString().substring(0, 13);
        pending.put(key, p);
        a.message(Look.message(Look.embed(title, text, Look.AMBER), Look.row(Look.button(Look.RED_BUTTON, "Evet, yap", "\u2705", "onayla|" + key),
                Look.button(Look.GRAY_BUTTON, "Vazgeç", "\u2716\uFE0F", "vazgec|" + key))));
    }

    // ------------------------------------------------------------------ dagitim

    /** @return bu sinifin isi miydi */
    boolean act(Answer a, Desk.Who who, String action, String player, String extra, JsonObject options)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Staff staff = plugin.staff();
        Staff.Actor by = new Staff.Actor(who.name, who.top);
        switch (action) {
            case "onayla": {
                Pending p = pending.get(player);
                if (p == null || p.until < System.currentTimeMillis()) {
                    a.text("Süresi geçti", "Komutu yeniden ver.", Look.GRAY);
                } else if (!p.user.equals(who.id)) {
                    a.text("Bu onay senin değil", "", Look.GRAY);
                } else {
                    pending.remove(player);
                    p.job.run(a);
                }
                return true;
            }
            case "vazgec":
                pending.remove(player);
                a.text("Vazgeçildi", "", Look.GRAY);
                return true;
            case "sunucu":
                a.message(Look.message(bot.panel.embed(true)));
                return true;
            case "konsol":
                if (Json.text(options, "komut").trim().isEmpty()) {
                    a.message(shortcuts());
                } else {
                    console(a, who, Json.text(options, "komut"));
                }
                return true;
            case "kisayol": {
                List<String> all = plugin.settings().consoleShortcuts;
                int i = Desk.page(player) - 1;
                if (i < all.size()) {
                    console(a, who, all.get(i));
                } else {
                    a.text("Bu kısayol artık yok", "", Look.GRAY);
                }
                return true;
            }
            case "duyuru":
                desk.result(a, who, desk.game(() -> staff.announce(by, Json.text(options, "metin"), Json.text(options, "ekranda").equals("true"))));
                return true;
            case "mesaj":
                desk.result(a, who, desk.game(() -> staff.tell(by, player, Json.text(options, "metin"))));
                return true;
            case "uyar":
                desk.result(a, who, desk.game(() -> staff.warn(by, player, Json.text(options, "sebep"))));
                return true;
            case "not":
                desk.result(a, who, desk.game(() -> staff.remark(by, player, Json.text(options, "metin"))));
                return true;
            case "temiz":
                desk.result(a, who, desk.game(() -> staff.clean(by, player)));
                return true;
            case "sicil":
                marks(a, player);
                return true;
            case "envanter":
                inventory(a, player);
                return true;
            case "koruma":
                check(a, who, options);
                return true;
            case "raporlar":
                reports(a);
                return true;
            case "raporgoster":
                show(a, player);
                return true;
            case "rapor":
                handle(a, who, player, extra);
                return true;
            case "grafik":
                chart(a, Json.text(options, "saat"));
                return true;
            case "yenile": {
                boolean ok = desk.game(plugin::reload);
                a.text(ok ? "Ayarlar yenilendi" : "Ayarlar okunamadı", ok ? plugin.activeChecks() + " kontrol açık.\nYapan: <@" + who.id + ">" : "Eskiler geçerli. Ayrıntısı konsolda.",
                        ok ? Look.GREEN : Look.GRAY);
                return true;
            }
            case "kontroller":
                controls(a);
                return true;
            case "bilgi":
                info(a);
                return true;
            case "banlar":
                bans(a, Desk.page(!extra.isEmpty() ? extra : Json.text(options, "sayfa")));
                return true;
            case "bakim":
                maintenance(a, who, by, options);
                return true;
            case "kapat":
                shutdown(a, who, by, options);
                return true;
            case "kapatma-iptal":
                desk.result(a, who, desk.game(() -> staff.cancelShutdown(by)));
                return true;
            case "yenihesap": {
                String t = extra.isEmpty() ? Json.text(options, "sure").trim() : extra;
                long ms = t.isEmpty() ? 600_000L : Punishments.duration(t);
                if (ms <= 0 && !t.equals("0")) {
                    a.text("Süre anlaşılamadı", "Örnek: `10m`, `1h` ya da serbest bırakmak için `0`", Look.GRAY);
                } else {
                    desk.result(a, who, desk.game(() -> staff.newcomers(by, ms)));
                }
                return true;
            }
            case "opal":
                desk.result(a, who, desk.game(() -> staff.deop(by, player)));
                return true;
            case "beyazliste":
                whitelist(a, who, by, options, player);
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------------------------ konsol

    private JsonObject shortcuts() {
        Settings s = plugin.settings();
        List<JsonObject> rows = new ArrayList<>();
        List<Object> row = new ArrayList<>();
        for (int i = 0; i < s.consoleShortcuts.size(); i++) {
            row.add(Look.button(Look.GRAY_BUTTON, Look.cut("/" + Policy.clean(s.consoleShortcuts.get(i)), 78), "\u25B6\uFE0F", "kisayol|" + (i + 1)));
            if (row.size() == 5) {
                rows.add(Look.row(row.toArray()));
                row.clear();
            }
        }
        row.add(Look.button(Look.BLUE_BUTTON, "Komut yaz", "\u2328\uFE0F", "komutyaz|-"));
        rows.add(Look.row(row.toArray()));
        return Look.message(Look.embed("Konsol", "Bir kısayola bas ya da `/konsol komut` yaz. Yazarken komutlar tamamlanır.\nKısayollar: config.yml > `discord.konsol.kisayollar`", Look.DARK),
                rows.toArray(new JsonObject[0]));
    }

    static JsonObject window() {
        return Json.object("custom_id", Look.ID + "konsol|-", "title", "Konsol komutu", "components", Json.array(Look.row(
                Json.object("type", 4, "custom_id", "komut", "label", "Komut (başında / olmadan)", "style", 1, "required", true, "max_length", 1000))));
    }

    private void console(Answer a, Desk.Who who, String raw) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String command = Policy.clean(raw);
        if (command.isEmpty()) {
            a.message(shortcuts());
            return;
        }
        String no = desk.game(() -> String.valueOf(bot.console.refuse(command)));
        if (!no.equals("null")) {
            a.text("Çalıştırılmadı", no, Look.GRAY);
            return;
        }
        if (desk.game(() -> bot.console.risky(command))) {
            ask(a, who, "Emin misin?", "Konsolda çalışacak komut:\n" + Policy.box(command), x -> execute(x, who, command));
            return;
        }
        execute(a, who, command);
    }

    /** Kim, neyi calistirdi: sunucu kaydina ve Discord'a yazilir. */
    void audit(Desk.Who who, String command) {
        plugin.getLogger().info("Discord konsol: " + who.tag + " (" + who.id + ") -> " + command);
        Settings s = plugin.settings();
        if (!bot.usable(s.consoleChannel)) {
            bot.run(() -> bot.say(true, "\u2328\uFE0F Konsol komutu", "<@" + who.id + ">\n" + Look.code(Look.cut(command, 1500)), Look.DARK));
        }
    }

    private void execute(Answer a, Desk.Who who, String command) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        audit(who, command);
        if (desk.game(() -> Console.last(command))) {
            a.text("Komut gönderildi", Policy.box("> " + command) + "Sunucu kapandığı için çıktısı gösterilemez.", Look.AMBER);
            Thread.sleep(800);
            bot.console.fire(command);
            return;
        }
        Console.Output o = bot.console.run(command);
        String out = String.join("\n", o.lines).trim();
        String title = !o.error.isEmpty() ? "Komut hata verdi" : !o.known ? "Böyle bir komut yok" : "Konsol";
        String body = !o.error.isEmpty() ? o.error : out.isEmpty() ? "" : out;
        int color = o.error.isEmpty() && o.known ? Look.GREEN : Look.GRAY;
        boolean big = body.length() > 3400;
        JsonObject e = Look.embed(title, Look.code("/" + Look.cut(command, 300)) + "\n" + (body.isEmpty() ? "Çalıştı, çıktı vermedi." : Policy.box(big ? body.substring(0, 1500) + "\n..." : body)), color);
        a.message(Look.message(e), big ? new Http.Attachment("cikti.txt", body.getBytes(StandardCharsets.UTF_8)) : null);
    }

    // ------------------------------------------------------------------ oyuncu

    private void marks(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (!plugin.log().database()) {
            a.text("Sicil yok", "Veritabanı kapalı.", Look.GRAY);
            return;
        }
        CompletableFuture<List<Log.Mark>> f = new CompletableFuture<>();
        plugin.log().marks(player, 25, f::complete);
        List<Log.Mark> all = f.get(12, TimeUnit.SECONDS);
        StringBuilder b = new StringBuilder();
        int warns = 0, punished = 0;
        for (Log.Mark m : all) {
            boolean note = m.kind.equals("not") || m.kind.equals("kontrol"), warn = m.kind.equals("uyari");
            warns += warn ? 1 : 0;
            punished += note || warn ? 0 : 1;
            String line = (note ? "\uD83D\uDCDD" : warn ? "\u26A0\uFE0F" : m.kind.contains("ban") ? "\uD83D\uDD28" : "\uD83D\uDC62") + " <t:" + m.time / 1000 + ":d> **"
                    + Look.plain(m.kind.replace("yetkili-", "")) + "** " + Look.plain(Look.cut(String.valueOf(m.reason), 150)) + " (" + Look.plain(String.valueOf(m.by)) + ")\n";
            if (b.length() + line.length() < 3900) {
                b.append(line);
            }
        }
        JsonObject e = Look.embed(Look.plain(player) + " sicili", all.isEmpty() ? "Tertemiz, hiç kayıt yok." : b.toString(), punished > 0 ? Look.RED : warns > 0 ? Look.AMBER : Look.GREEN);
        Look.footer(e, punished + " ceza, " + warns + " uyarı" + (all.size() == 25 ? " (son 25 kayıt)" : ""));
        a.message(Look.message(e));
    }

    private static void add(Map<String, Integer> to, ItemStack i) {
        if (i == null || i.getType().isAir()) {
            return;
        }
        String n = i.getType().name().toLowerCase(Locale.ROOT) + (i.getEnchantments().isEmpty() ? "" : " \u2728");
        to.merge(n, i.getAmount(), Integer::sum);
    }

    private static String list(Map<String, Integer> m) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (b.length() > 900) {
                b.append("...");
                break;
            }
            b.append(b.length() == 0 ? "" : ", ").append(Look.plain(e.getKey())).append(" \u00d7").append(e.getValue());
        }
        return b.length() == 0 ? "Boş" : b.toString();
    }

    private void inventory(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        PlayerData d = desk.find(player);
        if (d == null) {
            a.text(Look.plain(player) + " çevrimiçi değil", "Envanter yalnızca oyundayken görülebilir.", Look.GRAY);
            return;
        }
        JsonObject e = desk.near(d, () -> {
            PlayerInventory v = d.player.getInventory();
            Map<String, Integer> worn = new LinkedHashMap<>(), carried = new LinkedHashMap<>(), ender = new LinkedHashMap<>();
            for (ItemStack i : v.getArmorContents()) {
                add(worn, i);
            }
            add(worn, v.getItemInOffHand());
            for (ItemStack i : v.getStorageContents()) {
                add(carried, i);
            }
            for (ItemStack i : d.player.getEnderChest().getStorageContents()) {
                add(ender, i);
            }
            JsonObject x = Look.embed(Look.plain(d.name) + " envanteri", "", Look.RED);
            Look.head(x, plugin.settings(), d.name, d.id.toString());
            Look.wide(x, "Zırh ve sol el", list(worn));
            Look.wide(x, "Envanter", list(carried));
            Look.wide(x, "Ender sandığı", list(ender));
            Look.footer(x, "✨ büyülü | seviye " + d.player.getLevel());
            return x;
        });
        a.message(Look.message(e));
    }

    /** Profil kartina oyun bilgileri. */
    void details(JsonObject e, PlayerData d) throws InterruptedException, ExecutionException, TimeoutException {
        String[] v = desk.near(d, () -> {
            Player p = d.player;
            Location l = p.getLocation();
            long played = p.getStatistic(Statistic.PLAY_ONE_MINUTE) * 50L;
            return new String[]{String.format(Locale.ROOT, "%.0f can, %d açlık", p.getHealth(), p.getFoodLevel()),
                    (l.getWorld() == null ? "?" : Look.plain(l.getWorld().getName())) + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ(),
                    plugin.messages().plain("oyun-modu." + p.getGameMode().name().toLowerCase(Locale.ROOT)), Punishments.format(Math.max(60_000L, played)),
                    p.getFirstPlayed() > 0 ? "<t:" + p.getFirstPlayed() / 1000 + ":d>" : "-"};
        });
        String[] names = {"Durum", "Konum", "Mod", "Toplam oynama", "İlk giriş"};
        for (int i = 0; i < names.length; i++) {
            Look.field(e, names[i], v[i]);
        }
    }

    // ------------------------------------------------------------------ korumalar

    private void check(Answer a, Desk.Who who, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String name = Json.text(options, "ad").trim(), key = Json.text(options, "ayar"), value = Json.text(options, "deger").trim();
        Checks c = plugin.checks();
        if (name.isEmpty()) {
            StringBuilder b = new StringBuilder();
            Object last = null;
            for (CheckType t : CheckType.ALL) {
                if (t.category != last) {
                    b.append(last == null ? "" : "\n").append("\n**").append(t.category.title).append("**\n");
                    last = t.category;
                } else {
                    b.append(", ");
                }
                b.append(c.get(t).enabled ? "" : "~~").append(t.key()).append(c.get(t).enabled ? "" : "~~");
            }
            JsonObject e = Look.embed("Korumalar (" + Look.plain(c.level) + ")", b.toString().trim() + "\n\nAyrıntı: `/roseac koruma ad:Fly-A`\nDeğiştirme: `ad`, `ayar` ve `deger` birlikte", Look.RED);
            Look.footer(e, c.active() + " açık, " + c.punishing() + " ceza veriyor | üstü çizili: kapalı");
            a.message(Look.message(e));
            return;
        }
        CheckType t = CheckType.find(name);
        if (t == null) {
            a.text("Böyle bir koruma yok", "Liste için `/roseac koruma` yaz.", Look.GRAY);
            return;
        }
        if (!key.isEmpty() && !value.isEmpty()) {
            if (who.rank < Desk.ADMIN) {
                desk.refuse(a);
                return;
            }
            String now = desk.game(() -> {
                try {
                    return String.valueOf(c.change(t, key, value, plugin.punishments()));
                } catch (IOException e) {
                    plugin.getLogger().warning("Düzey dosyası yazılamadı: " + e.getMessage());
                    return "null";
                }
            });
            if (now.equals("null")) {
                a.text("Geçersiz değer", "aktif, engelle: `true` / `false`\nseviye: `dusuk`, `orta`, `yuksek`\nceza: " + Look.plain(String.join(", ", plugin.punishments().names()))
                        + "\nceza-vl, bildirim-vl: 1-1000 arası sayı", Look.GRAY);
                return;
            }
            plugin.alerts().staff(plugin.messages().text("discord.islem", "yetkili", new Staff.Actor(who.name, who.top).name(), "islem", t.display() + " " + key + ": " + now));
        }
        CheckConfig x = c.get(t);
        JsonObject e = Look.embed(t.display() + (x.enabled ? "" : " (kapalı)"), Look.plain(t.description), x.enabled ? Look.GREEN : Look.GRAY);
        Look.field(e, "aktif", String.valueOf(x.enabled));
        Look.field(e, "engelle", String.valueOf(x.block));
        Look.field(e, "seviye", CheckConfig.levelName(x.level));
        Look.field(e, "ceza", Look.plain(x.punishment));
        Look.field(e, "ceza-vl", Checks.number(x.punishAt));
        Look.field(e, "bildirim-vl", Checks.number(x.alertAt));
        Look.footer(e, "Düzey: " + c.level);
        a.message(Look.message(e));
    }

    // ------------------------------------------------------------------ raporlar

    private void reports(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<ReportTable.Page> f = new CompletableFuture<>();
        plugin.reports().page(0, 25, false, false, f::complete);
        ReportTable.Page all = f.get(12, TimeUnit.SECONDS);
        if (all == null || all.rows.isEmpty()) {
            a.text(all == null ? "Raporlar okunamadı" : "Rapor yok", "", all == null ? Look.GRAY : Look.GREEN);
            return;
        }
        StringBuilder b = new StringBuilder();
        List<Object> row = new ArrayList<>();
        for (Suspect p : all.rows) {
            String by = plugin.reports().by(p.id);
            if (b.length() < 3500) {
                b.append("**").append(Look.plain(p.name)).append("** ").append(p.count).append(" rapor (").append(p.people).append(" kişi), <t:").append(p.last / 1000).append(":R>: ")
                        .append(Look.plain(Look.cut(p.reports.get(0).reason, 80))).append(by.isEmpty() ? "" : " \uD83D\uDC40 " + Look.plain(by)).append('\n');
            }
            if (row.size() < 5) {
                row.add(Look.button(Look.GRAY_BUTTON, p.name, "\uD83D\uDCE3", "raporgoster|" + p.id.replace("-", "")));
            }
        }
        a.message(Look.message(Look.embed("Raporlanan oyuncular: " + all.total, b.toString(), Look.AMBER), Look.row(row.toArray())));
    }

    /** Dugmedeki tiresiz kimlik. */
    private static String dashed(String id) {
        return id.replaceFirst("^(.{8})(.{4})(.{4})(.{4})(.{12})$", "$1-$2-$3-$4-$5");
    }

    private void show(Answer a, String id) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<Suspect> f = new CompletableFuture<>();
        plugin.reports().suspect(dashed(id), f::complete);
        Suspect p = f.get(12, TimeUnit.SECONDS);
        if (p == null) {
            a.text("Bu oyuncunun raporu kalmamış", "", Look.GRAY);
        } else {
            a.message(Desk.report(plugin.settings(), p, plugin.reports().by(p.id)));
        }
    }

    private void handle(Answer a, Desk.Who who, String id, String what) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String name = new Staff.Actor(who.name, who.top).name();
        CompletableFuture<Suspect> f = new CompletableFuture<>();
        boolean take = what.equals("ustlen");
        if (take) {
            plugin.reports().claim(dashed(id), name, f::complete);
        } else {
            plugin.reports().close(dashed(id), what.equals("hakli") ? Reports.End.HAKLI : Reports.End.ASILSIZ, name, f::complete);
        }
        Suspect p = f.get(12, TimeUnit.SECONDS);
        if (p == null) {
            a.text("Bu raporlar zaten kapanmış", "", Look.GRAY);
            return;
        }
        a.text("Rapor: " + Look.plain(p.name), take ? "Üstlendin. İşin bitince **Haklı** ya da **Asılsız** ile kapat." : p.count + " rapor kapatıldı, raporlayanlara haber verildi.", Look.GREEN);
    }

    private void controls(Answer a) throws IOException {
        StringBuilder b = new StringBuilder();
        for (Session s : plugin.controls().active()) {
            b.append("**").append(Look.plain(s.name)).append("** ").append(Look.plain(s.state())).append(" (yetkili: ").append(Look.plain(s.staffName)).append(", <t:")
                    .append(s.started / 1000).append(":R>)\n");
        }
        a.text(b.length() == 0 ? "Süren kontrol yok" : "Süren kontroller", b.toString(), b.length() == 0 ? Look.GREEN : Look.AMBER);
    }

    // ------------------------------------------------------------------ sunucu

    private void chart(Answer a, String hours) throws IOException {
        int h = hours.isEmpty() ? 24 : Desk.page(hours);
        byte[] png = Chart.png(plugin.stats().last(h * 60), h * 60);
        JsonObject e = Look.embed("Son " + h + " saat", png == null ? "Bu sunucunun Java kurulumu resim çizemiyor.\n`" + Chart.spark(plugin.stats().last(h * 60), 60) + "`" : "", Look.RED);
        Look.field(e, "Oyuncu", String.valueOf(plugin.all().size()));
        Look.field(e, "TPS", String.format(Locale.ROOT, "%.1f", plugin.health().tps()));
        if (png != null) {
            e.add("image", Json.object("url", "attachment://grafik.png"));
        }
        a.message(Look.message(e), png == null ? null : new Http.Attachment("grafik.png", png));
    }

    private void info(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        List<String> worlds = desk.game(Alarm::count);
        List<String> on = new ArrayList<>(), off = new ArrayList<>();
        for (Plugin p : Bukkit.getPluginManager().getPlugins()) {
            (p.isEnabled() ? on : off).add(p.getName());
        }
        on.sort(String.CASE_INSENSITIVE_ORDER);
        JsonObject e = Look.embed("Sunucu bilgisi", Look.cut(String.join("\n", worlds), 2500), Look.RED);
        Look.field(e, "Yazılım", Look.plain(Look.cut(Bukkit.getName() + " " + Bukkit.getBukkitVersion(), 100)));
        Look.field(e, "Java", System.getProperty("java.version", "?"));
        Look.field(e, "TPS", String.format(Locale.ROOT, "%.1f", plugin.health().tps()));
        Look.field(e, "Bellek", Alarm.memory());
        double cpu = ManagementFactory.getOperatingSystemMXBean().getSystemLoadAverage();
        Look.field(e, "İşlemci", (cpu < 0 ? "" : String.format(Locale.ROOT, "yük %.1f, ", cpu)) + Runtime.getRuntime().availableProcessors() + " çekirdek");
        File here = plugin.getDataFolder().getAbsoluteFile();
        Look.field(e, "Boş disk", (here.getUsableSpace() >> 30) + " GB");
        Look.field(e, "Açık kaldığı süre", Punishments.format(ManagementFactory.getRuntimeMXBean().getUptime()));
        Look.wide(e, "Eklentiler (" + on.size() + ")", Look.plain(Look.cut(String.join(", ", on), 850)));
        if (!off.isEmpty()) {
            Look.wide(e, "Çalışmayan eklentiler", Look.plain(Look.cut(String.join(", ", off), 500)));
        }
        a.message(Look.message(e));
    }

    @SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
    private void bans(Answer a, int page) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        List<String> lines = desk.game(() -> {
            List<String> out = new ArrayList<>();
            BanList list = Bukkit.getBanList(BanList.Type.NAME);
            for (BanEntry b : (Collection<BanEntry>) (Collection) list.getBanEntries()) {
                String until = b.getExpiration() == null ? "süresiz" : "bitiş <t:" + b.getExpiration().getTime() / 1000 + ":R>";
                out.add("**" + Look.plain(String.valueOf(b.getTarget())) + "** " + until + ": " + Look.plain(Look.cut(String.valueOf(b.getReason()), 80)) + " (" + Look.plain(String.valueOf(b.getSource())) + ")");
            }
            return out;
        });
        if (lines.isEmpty()) {
            a.text("Yasaklı oyuncu yok", "Ban eklentisi kullanıyorsan yasaklar orada tutulur.", Look.GREEN);
            return;
        }
        int pages = (lines.size() + PAGE - 1) / PAGE, now = Math.min(page, pages);
        JsonObject e = Look.embed("Yasaklılar: " + lines.size(), String.join("\n", lines.subList((now - 1) * PAGE, Math.min(lines.size(), now * PAGE))), Look.RED);
        Look.footer(e, "Sayfa " + now + "/" + pages);
        JsonArray turn = new JsonArray();
        if (now > 1) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Önceki", "\u25C0\uFE0F", "banlar|-|" + (now - 1)));
        }
        if (now < pages) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Sonraki", "\u25B6\uFE0F", "banlar|-|" + (now + 1)));
        }
        a.message(turn.size() == 0 ? Look.message(e) : Look.message(e, Json.object("type", 1, "components", turn)));
    }

    private void maintenance(Answer a, Desk.Who who, Staff.Actor by, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        boolean on = Json.text(options, "durum").equals("ac");
        String why = Json.text(options, "sebep");
        if (!on || plugin.gate().closed()) {
            desk.result(a, who, desk.game(() -> plugin.staff().maintenance(by, on, why)));
            return;
        }
        ask(a, who, "Bakım modu açılsın mı?", "Yetkili olmayan herkes sunucudan atılır, bakım bitene kadar giremez.",
                x -> desk.result(x, who, desk.game(() -> plugin.staff().maintenance(by, true, why))));
    }

    private void shutdown(Answer a, Desk.Who who, Staff.Actor by, JsonObject options) throws IOException {
        int minutes = Json.text(options, "dakika").isEmpty() ? 5 : Math.max(0, Math.min(60, Json.number(options, "dakika", 5)));
        boolean restart = Json.text(options, "yeniden").equals("true");
        String why = Json.text(options, "sebep");
        ask(a, who, restart ? "Sunucu yeniden başlatılsın mı?" : "Sunucu kapatılsın mı?", (minutes == 0 ? "10 saniye" : minutes + " dakika")
                        + " geri sayılır, oyuncular ekranda uyarılır. İptal: `/yonet kapatma-iptal`"
                        + (restart ? "\nYeniden başlatma için `spigot.yml` içindeki `restart-script` ayarlı olmalı." : "\nKapandıktan sonra yeniden açılması barındırma paneline bağlıdır."),
                x -> desk.result(x, who, desk.game(() -> plugin.staff().shutdown(by, minutes == 0 ? 10 : minutes * 60, restart, why))));
    }

    private void whitelist(Answer a, Desk.Who who, Staff.Actor by, JsonObject options, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String what = Json.text(options, "islem");
        switch (what) {
            case "ekle":
            case "cikar":
                desk.result(a, who, desk.game(() -> plugin.staff().whitelist(by, player, what.equals("ekle"))));
                return;
            case "ac":
            case "kapat":
                desk.result(a, who, desk.game(() -> plugin.staff().whitelist(by, what.equals("ac"))));
                return;
            default:
                String names = desk.game(() -> {
                    List<String> out = new ArrayList<>();
                    for (OfflinePlayer p : Bukkit.getWhitelistedPlayers()) {
                        out.add(p.getName() == null ? p.getUniqueId().toString() : p.getName());
                    }
                    out.sort(String.CASE_INSENSITIVE_ORDER);
                    return (Bukkit.hasWhitelist() ? "\uD83D\uDFE2 Açık" : "\uD83D\uDD34 Kapalı") + ", " + out.size() + " kişi\n\n" + Look.plain(Look.cut(String.join(", ", out), 3000));
                });
                a.text("Beyaz liste", names, Look.RED);
        }
    }

    // ------------------------------------------------------------------ konsol kanali

    /** Konsol kanalina yazilan mesaj. */
    void typed(JsonObject m) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Settings s = plugin.settings();
        JsonObject author = Json.child(m, "author");
        JsonArray mine = Json.list(Json.child(m, "member"), "roles");
        Desk.Who w = new Desk.Who();
        w.id = Json.text(author, "id");
        w.tag = Json.text(author, "username");
        w.name = w.tag;
        w.top = bot.administrator(w.id, mine);
        boolean may = w.top;
        for (JsonElement e : mine) {
            may |= s.consoleRoles.contains(e.getAsString());
        }
        String path = "/channels/" + s.consoleChannel + "/messages", id = Json.text(m, "id"), command = Policy.clean(Json.text(m, "content"));
        String no = !may ? "Konsol yetkin yok." : desk.game(() -> String.valueOf(bot.console.refuse(command)));
        if (no.equals("null") && desk.game(() -> bot.console.risky(command))) {
            no = "Bu komut onay istiyor: `/konsol` ile çalıştır.";
        }
        if (!no.equals("null")) {
            react(path, id, "%E2%9B%94");
            bot.rest.call("POST", path, Json.object("content", no, "message_reference", Json.object("message_id", id, "fail_if_not_exists", false),
                    "allowed_mentions", Json.object("parse", new JsonArray())));
            return;
        }
        audit(w, command);
        if (desk.game(() -> Console.last(command))) {
            react(path, id, "%E2%9C%85");
            bot.console.fire(command);
            return;
        }
        Console.Output o = bot.console.run(command);
        react(path, id, o.known && o.error.isEmpty() ? "%E2%9C%85" : "%E2%9D%93");
    }

    private void react(String path, String id, String emoji) throws IOException {
        bot.rest.call("PUT", path + "/" + id + "/reactions/" + emoji + "/@me", null);
    }
}
