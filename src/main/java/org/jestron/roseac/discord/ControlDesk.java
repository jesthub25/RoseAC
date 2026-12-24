package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.control.Areas;
import org.jestron.roseac.control.Caller;
import org.jestron.roseac.control.Controls;
import org.jestron.roseac.control.Session;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.ReportTable;
import org.jestron.roseac.violation.ReportTable.Suspect;
import org.jestron.roseac.violation.Staff;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Discord'da /kontrol ve /rapor: oyundaki komutlarin karsiligi. Yetki {@link Desk} icinde denetlenir. */
final class ControlDesk {

    /** Bu cevaplar isin olmadigini soyler. */
    private static final List<String> REFUSALS = Arrays.asList("sinir", "komut.oyuncu-yok", "komut.kendin", "komut.gecersiz", "komut.hata", "kontrol.degil", "kontrol.zaten-yapiyorsun",
            "kontrol.yetkili-cekilemez", "kontrol.olu", "kontrol.alan-yok", "kontrol.alan-dolu", "kontrol.baskasinda", "kontrol.sure-yok", "kontrol.kod-yok", "kontrol.kod-gizli");

    private static final class Said {
        final String key;
        final String text;

        Said(String key, String text) {
            this.key = key;
            this.text = text;
        }
    }

    private final Bot bot;
    private final RoseAC plugin;
    private final Desk desk;
    private final ServerDesk server;

    ControlDesk(Bot bot, Desk desk, ServerDesk server) {
        this.bot = bot;
        this.plugin = bot.plugin;
        this.desk = desk;
        this.server = server;
    }

    // ------------------------------------------------------------------ komut tanimlari

    static JsonArray controlCommands(JsonObject player) {
        return Json.array(
                Desk.sub("baslat", "Oyuncuyu kontrole al; oyunda değilsen Discord'dan yürütürsün", player),
                Desk.sub("liste", "Süren kontroller"),
                Desk.sub("mesaj", "Kontroldeki oyuncuya yaz", player, Desk.option(3, "metin", "Mesaj", true, false)),
                Desk.sub("kod", "AnyDesk kodu", player, Desk.pick("islem", "Ne yapılsın (boş = göster)", false, "Göster", "goster", "Geldi say, süreyi durdur", "geldi", "Yeniden iste", "iste")),
                Desk.sub("sure", "İşleyen süreye 1 dakika ekle", player),
                Desk.sub("izin", "Oyundan çıkış izni ver ya da kaldır", player),
                Desk.sub("temiz", "Oyuncu temiz: bırak, raporlarını sil", player, Desk.option(3, "not", "Sicile yazılacak not", false, false)),
                Desk.sub("ban", "Hile bulundu: yasakla ve bitir", player, Desk.option(3, "sure", "Örnek: 30d, 12h. 0 = süresiz (boş = kontrol.yml'deki ilk süre)", false, false),
                        Desk.option(3, "sebep", "Oyuncuya gösterilen sebep", false, false)),
                Desk.sub("iptal", "Cezasız bitir, raporlar kalsın", player),
                Desk.sub("istatistik", "Son 30 günde kim kaç kontrol yaptı"),
                Desk.sub("alan", "Kontrol alanları", Desk.pick("islem", "Ne yapılsın", true, "Listele", "liste", "Oyuncunun yerini belirle", "oyuncu", "Yetkilinin yerini belirle", "yetkili",
                        "Çıkış yerini belirle", "cikis", "Çıkış yerini sil (HubThat'e dön)", "cikis-sil", "Alanı sil", "sil"),
                        Desk.option(3, "ad", "Alan adı (boş = ana)", false, true), Desk.option(3, "konum", "Yer olarak bu oyuncunun durduğu nokta alınır (boş = eşlenmiş hesabın)", false, true)));
    }

    static JsonArray reportCommands(JsonObject player) {
        return Json.array(
                Desk.sub("liste", "Raporlanan oyuncular, en çok raporlanan en üstte"),
                Desk.sub("goster", "Oyuncunun raporları", player),
                Desk.sub("ekle", "Oyuncuyu raporla", player, Desk.option(3, "sebep", "Şikayet sebebi", true, false)),
                Desk.sub("ustlen", "Raporlarını incelemeye al", player),
                Desk.sub("hakli", "Raporlar haklı: kapat ve sil", player),
                Desk.sub("asilsiz", "Raporlar asılsız: kapat ve sil", player));
    }

    JsonObject window(String what, String player) {
        JsonArray rows = new JsonArray();
        if (what.equals("ban")) {
            long first = plugin.rules().bans.get(0);
            rows.add(Look.row(Json.object("type", 4, "custom_id", "sure", "label", "Süre: 30d, 12h (0 = süresiz)", "style", 1, "required", true, "max_length", 20,
                    "value", first == 0 ? "0" : Punishments.brief(first))));
            rows.add(Look.row(Json.object("type", 4, "custom_id", "sebep", "label", "Sebep (oyuncu görür, boş = varsayılan)", "style", 1, "required", false, "max_length", 200)));
        } else {
            rows.add(Look.row(Json.object("type", 4, "custom_id", "metin", "label", "Mesaj (yalnızca oyuncu görür)", "style", 2, "required", true, "max_length", 250)));
        }
        return Json.object("custom_id", Look.ID + "kontrol|" + player + "|" + what, "title", Look.cut((what.equals("ban") ? "Kontrol, yasakla: " : "Yaz: ") + player, 45), "components", rows);
    }

    // ------------------------------------------------------------------ kontrol

    private static String name(Desk.Who who) {
        return new Staff.Actor(who.name, who.top).name();
    }

    private Links.Link link(Desk.Who who) {
        return bot.links == null ? null : bot.links.of(who.id);
    }

    /** Eslesmis hesabiyla oyundaysa ve kontrol izni varsa oyuncusu; degilse null. */
    private Player ingame(Desk.Who who) throws InterruptedException, ExecutionException, TimeoutException {
        Links.Link l = link(who);
        return l == null ? null : desk.game(() -> {
            Player p = Bukkit.getPlayer(l.player);
            return p != null && p.hasPermission("roseac.kontrol") ? p : null;
        });
    }

    void control(Answer a, Desk.Who who, String what, String player, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Controls c = plugin.controls();
        CompletableFuture<Said> f = new CompletableFuture<>();
        String title = "Hile kontrolü: " + Look.plain(player);
        switch (what) {
            case "liste":
                list(a);
                return;
            case "istatistik":
                statistics(a);
                return;
            case "alan":
                area(a, who, options);
                return;
            // Karttaki dugmeye yanlislikla basilinca kontrol bitmesin
            case "temizsor":
            case "iptalsor": {
                boolean clean = what.equals("temizsor");
                if (c.find(player) == null) {
                    a.text(title, "Bu kontrol zaten bitmiş.", Look.GRAY);
                    return;
                }
                server.ask(a, who, (clean ? "Temiz mi: " : "İptal edilsin mi: ") + Look.plain(player), clean ? "Oyuncu bırakılır, bütün raporları silinir." : "Kontrol cezasız biter, raporlar silinmez.",
                        x -> control(x, who, clean ? "temiz" : "iptal", player, options));
                return;
            }
            case "baslat": {
                Player me = ingame(who);
                if (me == null && !plugin.discord().reportsReady()) {
                    a.text("Kanal ayarlı değil", "Kontrolü Discord'dan yürütebilmen için config.yml içinde `discord.rapor.kanal` ya da `discord.bot.kanal` ayarlı olmalı.", Look.GRAY);
                    return;
                }
                c.pull(caller(who, me, f), player);
                break;
            }
            case "mesaj":
                c.message(caller(who, null, f), player, Json.text(options, "metin"));
                break;
            case "kod":
            case "kodugoster":
            case "kodgeldi":
            case "kodiste": {
                String how = what.equals("kod") ? Json.text(options, "islem") : what.substring(3);
                if (how.isEmpty() || how.equals("goster") || how.equals("ugoster")) {
                    c.code(caller(who, ingame(who), f), player, code -> f.complete(new Said("kod", code)));
                    break;
                }
                Session s = desk.game(() -> c.find(player));
                if (s != null && s.waiting() != how.equals("geldi")) {
                    a.text(title, s.waiting() ? "Zaten kod bekleniyor." : "Süre zaten durmuş.", Look.GRAY);
                    return;
                }
                c.toggleCode(caller(who, null, f), player);
                break;
            }
            case "sure":
                c.extend(caller(who, null, f), player);
                break;
            case "izin":
                c.toggleLeave(caller(who, null, f), player);
                break;
            case "temiz":
                c.clean(caller(who, null, f), player, Json.text(options, "not"));
                break;
            case "iptal":
                c.cancel(caller(who, null, f), player);
                break;
            case "ban": {
                String t = Json.text(options, "sure").trim();
                long ms = t.isEmpty() ? -1 : Punishments.length(t);
                if (!t.isEmpty() && ms < 0) {
                    a.text("Süre anlaşılamadı: " + Look.plain(t), "Örnek: `30d`, `12h`, süresiz için `0`", Look.GRAY);
                    return;
                }
                c.ban(caller(who, null, f), player, ms, Json.text(options, "sebep"));
                break;
            }
            default:
                a.text("Bu düğme artık çalışmıyor", "", Look.GRAY);
                return;
        }
        Said s = f.get(12, TimeUnit.SECONDS);
        if (s.key.equals("kod")) {
            a.text("AnyDesk kodu: " + Look.plain(player), "```\n" + s.text.replace("`", "") + "\n```Bunu yalnızca sen görüyorsun.", Look.GREEN);
        } else {
            a.text(title, Look.lines(s.text), REFUSALS.contains(s.key) ? Look.GRAY : Look.GREEN);
        }
    }

    private Caller caller(Desk.Who who, Player me, CompletableFuture<Said> f) {
        return Caller.discord(name(who), who.id, me, desk.actor(who), (key, text) -> f.complete(new Said(key, text)));
    }

    void list(Answer a) throws IOException {
        StringBuilder b = new StringBuilder();
        List<Object> row = new ArrayList<>();
        for (Session s : plugin.controls().active()) {
            b.append("**").append(Look.plain(s.name)).append("** ").append(Look.plain(s.state())).append(" (yetkili: ").append(Look.plain(s.staffName)).append(s.remote() == null ? "" : ", Discord")
                    .append(", <t:").append(s.started / 1000).append(":R>)\n");
            if (row.size() < 5) {
                row.add(Look.button(Look.BLUE_BUTTON, s.name, "\u2709\uFE0F", "kontrol|" + s.name + "|mesaj"));
            }
        }
        JsonObject e = Look.embed(b.length() == 0 ? "Süren kontrol yok" : "Süren kontroller", b.toString(), b.length() == 0 ? Look.GREEN : Look.AMBER);
        a.message(row.isEmpty() ? Look.message(e) : Look.message(e, Look.row(row.toArray())));
    }

    private void statistics(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<Map<String, int[]>> f = new CompletableFuture<>();
        plugin.log().controllers(System.currentTimeMillis() - 30 * 86_400_000L, f::complete);
        StringBuilder b = new StringBuilder();
        f.get(12, TimeUnit.SECONDS).forEach((name, n) -> b.append("**").append(Look.plain(name)).append("** ").append(n[0]).append(" kontrol, ").append(n[0] - n[1]).append(" yasak, ")
                .append(n[1]).append(" temiz\n"));
        a.text("Son 30 günün hile kontrolleri", b.length() == 0 ? "Hiç kontrol yapılmamış." : b.toString(), Look.AMBER);
    }

    // ------------------------------------------------------------------ alanlar

    private void area(Answer a, Desk.Who who, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Controls c = plugin.controls();
        String what = Json.text(options, "islem"), typed = Json.text(options, "ad").trim().toLowerCase(Locale.ROOT), name = typed.isEmpty() ? "ana" : typed;
        if (!name.matches("[a-z0-9_-]{1,24}")) {
            a.text("Alan adı olmaz: " + Look.plain(name), "Yalnızca harf (Türkçe karakter olmadan), rakam, `-` ve `_`.", Look.GRAY);
            return;
        }
        CompletableFuture<Said> f = new CompletableFuture<>();
        Caller by = caller(who, null, f);
        boolean ok = true;
        String done = "";
        if (what.equals("sil")) {
            if (c.areas().get(name) == null) {
                a.text("Böyle bir alan yok: " + Look.plain(name), "", Look.GRAY);
                return;
            }
            ok = desk.game(() -> c.remove(by, name));
            done = "Alan silindi: " + name;
        } else if (what.equals("cikis-sil")) {
            ok = desk.game(() -> c.exit(by, null));
            done = "Çıkış yeri silindi";
        } else if (!what.equals("liste")) {
            String place = Json.text(options, "konum").trim();
            Links.Link l = link(who);
            PlayerData d = desk.find(place.isEmpty() && l != null ? l.name : place);
            if (d == null) {
                a.text(place.isEmpty() ? "Yer belli değil" : Look.plain(place) + " çevrimiçi değil", "Belirlemek istediğin yerde duran bir oyuncunun adını `konum` seçeneğine yaz.", Look.GRAY);
                return;
            }
            Location at = desk.near(d, () -> d.player.getLocation());
            ok = desk.game(() -> what.equals("cikis") ? c.exit(by, at) : c.set(by, name, what.equals("oyuncu") ? at : null, what.equals("yetkili") ? at : null));
            done = (what.equals("cikis") ? "Çıkış yeri" : name + (what.equals("oyuncu") ? ": oyuncunun yeri" : ": yetkilinin yeri")) + " ayarlandı";
        }
        if (!ok) {
            a.text("Kaydedilemedi", "Ayrıntısı sunucu konsolunda.", Look.GRAY);
            return;
        }
        StringBuilder b = new StringBuilder();
        for (Areas.Area x : c.areas().all()) {
            b.append("**").append(Look.plain(x.name)).append("** oyuncu: ").append(x.player == null ? "-" : Look.plain(x.player.text())).append(", yetkili: ")
                    .append(x.staff == null ? "-" : Look.plain(x.staff.text())).append('\n');
        }
        b.append(b.length() == 0 ? "Henüz alan yok.\n" : "").append("Çıkış: ").append(Look.plain(desk.game(c::exitText)));
        a.text(done.isEmpty() ? "Kontrol alanları" : Look.plain(done), b.toString(), Look.GREEN);
    }

    // ------------------------------------------------------------------ raporlar

    void report(Answer a, Desk.Who who, String what, String player, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        switch (what) {
            case "liste":
                reports(a);
                break;
            case "goster":
                show(a, player);
                break;
            case "ekle":
                add(a, who, player, Json.text(options, "sebep"));
                break;
            default:
                handle(a, who, player, what);
                break;
        }
    }

    private void add(Answer a, Desk.Who who, String player, String reason) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (!plugin.settings().reports) {
            a.text("Raporlar kapalı", "config.yml: `discord.rapor.aktif`", Look.GRAY);
            return;
        }
        Reports.Target t = desk.game(() -> plugin.reports().target(player));
        if (t == null) {
            a.text(Look.plain(player) + " bulunamadı", "Yalnızca oyunda olan ya da son yarım saatte çıkan oyuncular raporlanabilir.", Look.GRAY);
            return;
        }
        Links.Link l = link(who);
        UUID by = l != null ? l.player : UUID.nameUUIDFromBytes(("discord:" + who.id).getBytes(StandardCharsets.UTF_8));
        int wait = plugin.reports().wait(by);
        if (wait > 0) {
            a.text("Biraz bekle", "Yeni rapor için " + wait + " saniye kaldı.", Look.GRAY);
            return;
        }
        CompletableFuture<Reports.Added> f = new CompletableFuture<>();
        plugin.reports().add(by, l != null ? l.name : name(who), t, reason, f::complete);
        Reports.Added r = f.get(12, TimeUnit.SECONDS);
        if (r == null) {
            a.text("Raporlara ulaşılamıyor", "Birazdan yeniden dene.", Look.GRAY);
        } else if (r.report == null) {
            a.text("Raporun zaten kayıtlı", Look.plain(t.name) + " için " + Punishments.format(Math.max(60_000L, r.wait)) + " sonra yeniden raporlayabilirsin.", Look.GRAY);
        } else {
            a.text("Rapor alındı: " + Look.plain(t.name), Look.plain(r.report.reason) + "\nÜstünde toplam " + r.total + " rapor var.", Look.GREEN);
        }
    }

    void reports(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException {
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
                b.append(Bukkit.getPlayer(UUID.fromString(p.id)) == null ? "\u26AA" : "\uD83D\uDFE2").append(" **").append(Look.plain(p.name)).append("** ").append(p.count).append(" rapor (")
                        .append(p.people).append(" kişi), <t:").append(p.last / 1000).append(":R>: ").append(Look.plain(Look.cut(p.reports.get(0).reason, 80)))
                        .append(by.isEmpty() ? "" : " \uD83D\uDC40 " + Look.plain(by)).append('\n');
            }
            if (row.size() < 5) {
                row.add(Look.button(Look.GRAY_BUTTON, p.name, "\uD83D\uDCE3", "raporgoster|" + p.id.replace("-", "")));
            }
        }
        a.message(Look.message(Look.embed("Raporlanan oyuncular: " + all.total, b.toString(), Look.AMBER), Look.row(row.toArray())));
    }

    /** Dugmedeki tiresiz kimlik; ad ise oldugu gibi kalir. */
    private static String dashed(String id) {
        return id.replaceFirst("^(\\p{XDigit}{8})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{4})(\\p{XDigit}{12})$", "$1-$2-$3-$4-$5");
    }

    void show(Answer a, String id) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<Suspect> f = new CompletableFuture<>();
        plugin.reports().suspect(dashed(id), f::complete);
        Suspect p = f.get(12, TimeUnit.SECONDS);
        if (p == null) {
            a.text("Bu oyuncunun raporu yok", "", Look.GRAY);
        } else {
            a.message(Desk.report(plugin.settings(), p, plugin.reports().by(p.id)));
        }
    }

    private void handle(Answer a, Desk.Who who, String id, String what) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<Suspect> f = new CompletableFuture<>();
        boolean take = what.equals("ustlen");
        if (take) {
            plugin.reports().claim(dashed(id), name(who), f::complete);
        } else {
            plugin.reports().close(dashed(id), what.equals("hakli") ? Reports.End.HAKLI : Reports.End.ASILSIZ, name(who), f::complete);
        }
        Suspect p = f.get(12, TimeUnit.SECONDS);
        if (p == null) {
            a.text("Bu raporlar zaten kapanmış", "", Look.GRAY);
            return;
        }
        a.text("Rapor: " + Look.plain(p.name), take ? "Üstlendin. İşin bitince **Haklı** ya da **Asılsız** ile kapat." : p.count + " rapor kapatıldı, raporlayanlara haber verildi.", Look.GREEN);
    }
}
