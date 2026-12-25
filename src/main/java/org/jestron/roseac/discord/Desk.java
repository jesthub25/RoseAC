package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.gui.LevelMenu;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Appeals;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.ReportTable.Report;
import org.jestron.roseac.violation.ReportTable.Suspect;
import org.jestron.roseac.violation.Staff;
import org.jestron.roseac.violation.Tickets;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

/** Discord'dan gelen her sey: /roseac ve /bagla komutlari, dugmeler, pencereler. Yetki her seferinde yeniden denetlenir. */
final class Desk {

    static final int VIEW = 1;
    static final int ADMIN = 2;
    private static final int PAGE = 10;
    /** Bir sey degistirenler: yetkili ister, cevabi herkese gorunur. */
    private static final List<String> CHANGES = Arrays.asList("dondur", "at", "ban", "af", "sifirla", "muaf", "duzey", "uyar", "not", "temiz", "duyuru", "mesaj", "yenile",
            "bakim", "kapat", "kapatma-iptal", "yenihesap", "opal", "beyazliste", "sohbet", "unmute");
    /** Discord'da kisiye sag tik > Uygulamalar. */
    static final String MENU = "Oyuncu dosyası";
    /** Alt komutlari olan ust komutlar. */
    private static final List<String> GROUPS = Arrays.asList("kontrol", "rapor", "yasak", "vanish", "mute", "vpn", "savas", "itiraz", "destek");
    /** Bu ust komutlarin altinda yalniz bakanlar; gerisi yetkili ister. */
    private static final List<String> LOOKS = Arrays.asList("liste", "istatistik", "goster", "bilgi", "durum", "bak");
    /** Cevabi yalniz isteyene gorunen kontrol isleri: kod ve ara islemler. */
    private static final List<String> QUIET = Arrays.asList("kod", "kodugoster", "mesaj", "sure", "izin", "alan");
    private static final List<String> CONSOLE = Arrays.asList("konsol", "kisayol", "komutyaz");

    /** Etkilesimi yapan kisi. */
    static final class Who {
        String id;
        String name;
        String tag;
        boolean top;
        /** Discord rolleri. */
        final Set<String> roles = new HashSet<>();
        int rank;
        /** Eslesmis oyun hesabinda roseac.kontrol izni var. */
        boolean control;
        /** Konsol komutu gonderebilir. */
        boolean console;
    }

    private final Bot bot;
    private final RoseAC plugin;
    private final ServerDesk server;
    final AppealDesk appeals;
    final VpnDesk vpn;
    private final FightDesk fights;
    final TicketDesk tickets;
    /** Cevaplar oyunu ve baglantiyi bekletmesin; ayni anda birkac yetkili calisabilir. */
    private final ScheduledExecutorService pool = Executors.newScheduledThreadPool(6, Desk::thread);
    /** Sure uzatma ayri: butun cevaplar sunucuyu beklerken de zamaninda gitmeli. */
    private final ScheduledExecutorService late = Executors.newScheduledThreadPool(2, Desk::thread);

    Desk(Bot bot) {
        this.bot = bot;
        this.plugin = bot.plugin;
        this.server = new ServerDesk(bot, this);
        this.appeals = new AppealDesk(bot, this);
        this.vpn = new VpnDesk(bot.plugin, this);
        this.fights = new FightDesk(bot.plugin, this);
        this.tickets = new TicketDesk(bot, this);
    }

    private static Thread thread(Runnable r) {
        Thread t = new Thread(r, "RoseAC-bot-cevap");
        // Islemci doluysa once oyun
        t.setPriority(Thread.MIN_PRIORITY + 1);
        t.setDaemon(true);
        return t;
    }

    void close() {
        pool.shutdownNow();
        late.shutdownNow();
    }

    /** Arka planda yapilacak is; hatasi konsola ya da /yonet bot'a duser. */
    interface Job {
        void run() throws IOException, InterruptedException, ExecutionException, TimeoutException;
    }

    void work(Job j) {
        later(j, 0);
    }

    void later(Job j, long ms) {
        try {
            pool.schedule(() -> {
                try {
                    j.run();
                } catch (IOException | TimeoutException e) {
                    bot.problem = "Discord'a ulaşılamadı: " + (e instanceof Answer.Refused ? e.getMessage() : e.getClass().getSimpleName());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException | RuntimeException e) {
                    plugin.error(e instanceof ExecutionException ? e.getCause() : e);
                }
            }, ms, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
    }

    // ------------------------------------------------------------------ komut tanimlari

    static JsonObject option(int type, String name, String about, boolean required, boolean auto) {
        JsonObject o = Json.object("type", type, "name", name, "description", about, "required", required);
        if (auto) {
            o.addProperty("autocomplete", true);
        }
        return o;
    }

    static JsonObject sub(String name, String about, Object... options) {
        return Json.object("type", 1, "name", name, "description", about, "options", Json.array(options));
    }

    static JsonObject pick(String name, String about, boolean required, String... pairs) {
        JsonObject o = option(3, name, about, required, false);
        JsonArray c = new JsonArray();
        for (int i = 0; i < pairs.length; i += 2) {
            c.add(Json.object("name", pairs[i], "value", pairs[i + 1]));
        }
        o.add("choices", c);
        return o;
    }

    static JsonArray commands(RoseAC plugin) {
        JsonObject player = option(3, "oyuncu", "Oyuncu adı", true, true);
        JsonObject level = option(3, "duzey", "Koruma düzeyi", true, true);
        JsonArray all = Json.array(
                Json.object("type", 1, "name", Look.command(), "description", "RoseAC yönetimi", "options", Json.array(
                        sub("durum", "TPS, eklenti yükü, koruma düzeyi ve bu açılışın sayıları"),
                        sub("oyuncular", "Çevrimiçi oyuncular, en şüpheli en üstte"),
                        sub("profil", "Oyuncunun şu anki durumu", player),
                        sub("gecmis", "Oyuncunun kayıtlı ihlalleri", player, option(4, "sayfa", "Sayfa numarası", false, false)),
                        sub("dondur", "Oyuncuyu dondur ya da çöz", player),
                        sub("at", "Oyuncuyu sunucudan at", player, option(3, "sebep", "Oyuncuya gösterilen sebep", false, false)),
                        sub("ban", "Oyuncuyu yasakla", player, option(3, "sure", "Örnek: 7d, 12h, 30m. Boş ya da 0 = süresiz", false, false),
                                option(3, "sebep", "Oyuncuya gösterilen sebep", false, false)),
                        sub("af", "Oyuncunun yasağını kaldır", player),
                        sub("sifirla", "Oyuncunun ihlal puanlarını sıfırla", player),
                        sub("muaf", "Oyuncuyu geçici olarak kontrol etme", player, option(3, "sure", "Örnek: 10m, 1h. 0 = muafiyeti bitir (boş = 10m)", false, false)),
                        sub("duzey", "Koruma düzeyini değiştir", level),
                        sub("ozet", "Son 24 saatin özeti"),
                        sub("dosya", "Oyuncunun her şeyi tek kartta: ban, mute, sicil, ihlaller, VPN, itirazlar", player),
                        sub("sicil", "Oyuncunun cezaları, uyarıları ve notları", player),
                        sub("uyar", "Oyuncuyu ekranında uyar, siciline işle", player, option(3, "sebep", "Oyuncuya gösterilen sebep", true, false)),
                        sub("not", "Oyuncunun siciline yalnızca yetkililerin gördüğü not ekle", player, option(3, "metin", "Not", true, false)),
                        sub("temiz", "Yanlış uyarı: puanlarını sil, 10 dakika kontrol etme", player),
                        sub("envanter", "Oyuncunun envanteri ve ender sandığı", player),
                        sub("koruma", "Korumaları listele ya da birini değiştir", option(3, "ad", "Koruma, örnek: Fly-A", false, true),
                                pick("ayar", "Değiştirilecek ayar", false, "aktif", "aktif", "engelle", "engelle", "seviye", "seviye", "ceza", "ceza", "ceza-vl", "ceza-vl", "bildirim-vl", "bildirim-vl"),
                                option(3, "deger", "Yeni değer: true, orta, kick, 20...", false, false)),
                        sub("raporlar", "Raporlanan oyuncular, en çok raporlanan en üstte"),
                        sub("grafik", "Oyuncu sayısı ve TPS grafiği", pick("saat", "Ne kadar geriye", false, "Son 1 saat", "1", "Son 6 saat", "6", "Son 24 saat", "24")),
                        sub("duyuru", "Sunucuya duyuru yap", option(3, "metin", "Duyuru; &a gibi renkler olur", true, false), option(5, "ekranda", "Ekranın ortasında da göster", false, false)),
                        sub("mesaj", "Oyuncuya özel mesaj gönder", player, option(3, "metin", "Mesaj", true, false)),
                        sub("yenile", "RoseAC ayar dosyalarını yeniden yükle"),
                        sub("yardim", "Botun komutları"))),
                Json.object("type", 1, "name", "konsol", "description", "Sunucu konsolunda komut çalıştır",
                        "options", Json.array(option(3, "komut", "Komut; yazarken tamamlanır. Boş bırakırsan kısayollar çıkar", false, true))),
                Json.object("type", 1, "name", "yonet", "description", "Sunucu yönetimi", "options", Json.array(
                        sub("bilgi", "Bellek, dünyalar, eklentiler, çalışma süresi"),
                        sub("bot", "Botun bağlantısı, gecikmesi, kanalları ve sorunları"),
                        sub("bakim", "Bakım modu: yalnızca yetkililer girebilir", pick("durum", "Aç ya da kapat", true, "Aç", "ac", "Kapat", "kapat"),
                                option(3, "sebep", "Oyunculara gösterilen sebep", false, false)),
                        sub("kapat", "Geri sayımla kapat ya da yeniden başlat", option(4, "dakika", "Kaç dakika sonra (0-60, boş = 5)", false, false),
                                option(5, "yeniden", "Yeniden başlat", false, false), option(3, "sebep", "Oyunculara gösterilen sebep", false, false)),
                        sub("kapatma-iptal", "Geri sayımı iptal et"),
                        sub("beyazliste", "Beyaz liste", pick("islem", "Ne yapılsın", true, "Listele", "liste", "Ekle", "ekle", "Çıkar", "cikar", "Aç", "ac", "Kapat", "kapat"),
                                option(3, "oyuncu", "Ekle ve çıkar için oyuncu adı", false, false)),
                        sub("banlar", "Yasaklı oyuncular", option(4, "sayfa", "Sayfa numarası", false, false)),
                        sub("sohbet", "Oyun sohbetini kilitle, yavaşlat ya da temizle", pick("islem", "Ne yapılsın", true, "Kilitle", "kilitle", "Aç", "ac", "Temizle", "temizle", "Yavaş mod", "yavas"),
                                option(4, "saniye", "Yavaş modda iki mesaj arası (0 = kapat, boş = 5)", false, false)),
                        sub("yetkilikontrol", "Yetkililerin yaptıkları, oyun süreleri, yetki sınırları", pick("sure", "Ne kadar geriye", false, "Son 7 gün", "7", "Son 30 gün", "30", "Hepsi", "0")),
                        sub("yenihesap", "Hiç oynamamış hesapların girişini durdur", option(3, "sure", "Örnek: 10m, 1h. 0 = serbest bırak", false, false)))),
                Json.object("type", 1, "name", "kontrol", "description", "Hile kontrolü (SS)", "options", ControlDesk.controlCommands(player)),
                Json.object("type", 1, "name", "rapor", "description", "Oyuncu raporları", "options", ControlDesk.reportCommands(player)),
                Json.object("type", 1, "name", "yasak", "description", "Ban sistemi: yasakla, affet, listele", "options", BanDesk.banCommands(player)),
                Json.object("type", 1, "name", "mute", "description", "Susturma: sustur, kaldır, listele", "options", BanDesk.muteCommands(player)),
                Json.object("type", 1, "name", "vanish", "description", "Gizli yetkililer", "options", BanDesk.vanishCommands(player)),
                Json.object("type", 1, "name", "vpn", "description", "VPN engeli", "options", VpnDesk.commands(player)),
                Json.object("type", 1, "name", "savas", "description", "Savaş (combat log): kimler savaşta, kimler kaçtı", "options", FightDesk.commands(player)),
                Json.object("type", 1, "name", "sunucu", "description", "Sunucu açık mı, kimler oyunda"),
                Json.object("type", 1, "name", "bagla", "description", "Discord hesabını Minecraft hesabınla eşle",
                        "options", Json.array(option(3, "kod", "Oyunda /roseac bagla yazınca çıkan kod", true, false))),
                Json.object("type", 2, "name", MENU));
        if (plugin.settings().appeals) {
            all.add(Json.object("type", 1, "name", "itiraz", "description", "Banına itiraz et ya da itirazının durumuna bak", "options", AppealDesk.commands()));
            all.add(Json.object("type", 1, "name", "itirazlar", "description", "Ban itirazları (yetkili)", "options", AppealDesk.listCommands()));
        }
        if (plugin.ticketRules().active) {
            all.add(Json.object("type", 1, "name", "destek", "description", "Destek talepleri", "options", TicketDesk.commands()));
        }
        return all;
    }

    /** Ayristirilmis etkilesim. */
    private static final class Task {
        JsonObject raw;
        int type;
        String action = "";
        String player = "";
        String extra = "";
        String typing = "";
        JsonObject options = new JsonObject();
        Answer answer;
    }

    // ------------------------------------------------------------------ dagitim

    void handle(JsonObject i) {
        try {
            Task t = parse(i);
            if (t == null) {
                return;
            }
            // Pencere acanlar ve ad tamamlama ertelenemez. Sure kuyrukta beklerken de isler: Discord 3 saniyede cevap ister
            if (t.type == 5 || t.type == 2 && !opens(t.action, t.extra) || t.type == 3 && !asks(t.action, t.extra)) {
                late.schedule(t.answer::defer, 1500, TimeUnit.MILLISECONDS);
            }
            pool.execute(() -> run(t));
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        } catch (RuntimeException e) {
            plugin.error(e);
        }
    }

    /** Pencere acan komut. */
    private static boolean opens(String action, String extra) {
        return action.equals("itiraz") && extra.equals("yaz");
    }

    private static boolean grouped(String action) {
        return GROUPS.contains(action);
    }

    private static boolean changes(String action, String extra) {
        return grouped(action) ? !LOOKS.contains(extra) : CHANGES.contains(action);
    }

    /** Bu dugmeler once pencere acar. */
    private static boolean asks(String action, String extra) {
        return Arrays.asList("at", "ban", "uyar", "komutyaz").contains(action) || action.equals("kontrol") && Arrays.asList("ban", "mesaj").contains(extra)
                || action.equals("itiraz") && (AppealDesk.STAFF.contains(extra) || extra.equals("yaz") || extra.equals("cevapla")) || action.equals("destek") && TicketDesk.asks(extra);
    }

    /** @return bu botun isi degilse null */
    private Task parse(JsonObject i) {
        int type = Json.number(i, "type", 0);
        JsonObject data = Json.child(i, "data");
        String action = "", player = "", extra = "", typing = "";
        JsonObject options = new JsonObject();
        if (type == 2 || type == 4) {
            action = Json.text(data, "name");
            action = action.equals(Look.command()) ? "roseac" : action;
            if (action.equals(MENU)) {
                action = "dosya";
                Links.Link l = bot.links == null ? null : bot.links.of(Json.text(data, "target_id"));
                player = l == null ? "" : l.name;
            }
            JsonArray list = Json.list(data, "options");
            if ((action.equals("roseac") || action.equals("yonet") || grouped(action)) && list.size() > 0) {
                String sub = Json.text(list.get(0).getAsJsonObject(), "name");
                list = Json.list(list.get(0).getAsJsonObject(), "options");
                extra = grouped(action) ? sub : "";
                action = grouped(action) ? action : sub;
            }
            for (JsonElement e : list) {
                options.add(Json.text(e.getAsJsonObject(), "name"), e.getAsJsonObject().get("value"));
                typing = Json.text(e.getAsJsonObject(), "focused").equals("true") ? Json.text(e.getAsJsonObject(), "name") : typing;
            }
            player = player.isEmpty() ? Json.text(options, "oyuncu").trim() : player;
            extra = grouped(action) ? extra : Json.text(options, "sayfa");
        } else if (type == 3 || type == 5) {
            String[] id = Json.text(data, "custom_id").split("\\|", 4);
            if (id.length < 3 || !Look.ID.equals(id[0] + "|")) {
                return null;
            }
            action = id[1];
            player = id[2];
            extra = id.length > 3 ? id[3] : "";
            JsonArray picked = Json.list(data, "values");
            if (picked.size() > 0) {
                options.addProperty("secim", picked.get(0).getAsString());
            }
            for (JsonElement row : Json.list(data, "components")) {
                for (JsonElement e : Json.list(row.getAsJsonObject(), "components")) {
                    options.addProperty(Json.text(e.getAsJsonObject(), "custom_id"), Json.text(e.getAsJsonObject(), "value"));
                }
                // Yeni bicim: her alan kendi etiketinin icinde
                JsonObject one = Json.child(row.getAsJsonObject(), "component");
                if (one.has("value")) {
                    options.addProperty(Json.text(one, "custom_id"), Json.text(one, "value"));
                }
                JsonObject sent = Json.child(Json.child(data, "resolved"), "attachments");
                for (JsonElement f : Json.list(one, "values")) {
                    if (sent.has(f.getAsString())) {
                        if (!options.has("dosyalar")) {
                            options.add("dosyalar", new JsonArray());
                        }
                        options.getAsJsonArray("dosyalar").add(sent.get(f.getAsString()));
                    }
                }
            }
        } else {
            return null;
        }
        boolean turning = type == 3 && ((action.equals("gecmis") || action.equals("banlar")) && !extra.isEmpty() || action.equals("onayla") || action.equals("vazgec") || action.equals("yardim") && options.has("secim"));
        // Bakma cevaplari yalniz sorana, degistiren komutlar herkese gorunur
        boolean hidden = !(type == 2 && changes(action, extra) && !action.equals("not") && !(grouped(action) && QUIET.contains(extra)) || Arrays.asList("af", "unmute", "opal", "yenihesap", "sunucu").contains(action));
        Task t = new Task();
        t.raw = i;
        t.type = type;
        t.action = action;
        t.player = player;
        t.extra = extra;
        t.typing = typing;
        t.options = options;
        t.answer = new Answer(bot.rest.api, bot.app, i, hidden || action.equals("itiraz") || action.equals("destek"), turning || type == 3 && action.equals("destek") && extra.startsWith("puan"));
        return t;
    }

    private void run(Task t) {
        JsonObject i = t.raw, options = t.options;
        int type = t.type;
        String action = t.action, player = t.player, extra = t.extra, typing = t.typing;
        Answer answer = t.answer;
        try {
            // Oyuncularin isleri: yetki istemez, ozel mesajdaki dugmeden de gelir
            if (type != 4 && action.equals("itiraz") && AppealDesk.VISITOR.contains(extra)) {
                boolean direct = Json.text(i, "guild_id").isEmpty();
                if (!direct && !Json.text(i, "guild_id").equals(bot.guild)) {
                    answer.text("Burada kullanılamaz", "Bu komut yalnızca ayarlı Discord sunucusunda çalışır.", Look.GRAY);
                } else if (type != 5 && (extra.equals("yaz") || extra.equals("cevapla"))) {
                    appeals.window(answer, player, extra);
                } else {
                    appeals.visitor(answer, visitor(i), player, extra, options);
                }
                return;
            }
            // Puan dugmeleri ozel mesajda durur
            if (type == 3 && action.equals("destek") && extra.startsWith("puan") && Json.text(i, "guild_id").isEmpty()) {
                tickets.handle(answer, i, visitor(i), type, player, extra, options);
                return;
            }
            if (bot.guild.isEmpty() || !Json.text(i, "guild_id").equals(bot.guild)) {
                if (type != 4) {
                    answer.text("Burada kullanılamaz", "Bu komut yalnızca ayarlı Discord sunucusunda çalışır.", Look.GRAY);
                }
                return;
            }
            if (type != 4 && action.equals("destek")) {
                tickets.handle(answer, i, person(i), type, player, extra, options);
                return;
            }
            Who who = who(i);
            if (type == 4) {
                answer.choices(action.equals("konsol") ? who.console ? suggest(who.id, Json.text(options, "komut")) : new JsonArray()
                        : who.rank >= VIEW ? choices(action, extra, typing, options) : new JsonArray());
                return;
            }
            if (action.equals("bagla")) {
                link(answer, who, Json.text(options, "kod"));
                return;
            }
            if (CONSOLE.contains(action)) {
                if (!plugin.settings().console) {
                    answer.text("Konsol kapalı", "Açmak için config.yml içinde `discord.konsol.aktif: true` yap ve `/roseac yenile` yaz.", Look.GRAY);
                    return;
                }
                if (!who.console) {
                    answer.text("Konsol yetkin yok", "Bunu yalnızca Discord yöneticileri ve `discord.konsol.roller` listesindeki roller kullanabilir.", Look.GRAY);
                    return;
                }
            } else if (action.equals("opal") ? !who.top && !who.console : who.rank < (changes(action, extra) ? ADMIN : VIEW) && !(action.equals("kontrol") && who.control)
                    && !(action.equals("sunucu") && plugin.settings().panelPublic) && !action.equals("onayla") && !action.equals("vazgec")) {
                refuse(answer);
                return;
            }
            if (type == 3 && action.equals("komutyaz")) {
                answer.modal(ServerDesk.window());
                return;
            }
            if (type == 3 && action.equals("itiraz")) {
                appeals.window(answer, player, extra);
                return;
            }
            if (type == 3 && asks(action, extra)) {
                answer.modal(action.equals("kontrol") ? server.controls.window(extra, player) : window(action, player));
                return;
            }
            act(answer, who, action, player, extra, options, type);
        } catch (TimeoutException e) {
            quiet(answer, "Sunucu cevap vermiyor", "Oyun sunucusu şu an çok yoğun, birazdan yeniden dene.");
        } catch (IOException e) {
            // Etkilesimin anahtari iletide gecmez: yalniz Discord'un kendi aciklamasi yazilir
            bot.problem = "Discord'a cevap verilemedi: " + (e instanceof Answer.Refused ? e.getMessage() : e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException e) {
            plugin.error(e instanceof ExecutionException ? e.getCause() : e);
            quiet(answer, "Bir hata oluştu", "Ayrıntısı sunucu konsolunda.");
        }
    }

    private static void quiet(Answer a, String title, String text) {
        try {
            a.text(title, text, Look.GRAY);
        } catch (IOException ignored) {
            // Discord da cevap vermiyor
        }
    }

    void refuse(Answer a) throws IOException {
        a.text("Yetkin yok", "Bunu yapabilmek için ayarlı bir yetkili rolün olmalı ya da oyunda `/roseac bagla` yazıp hesabını eşlemelisin.", Look.GRAY);
    }

    /** Konsol kanalina yazilan mesaj. */
    void typed(JsonObject m) {
        try {
            pool.execute(() -> {
                try {
                    server.typed(m);
                } catch (IOException | TimeoutException e) {
                    bot.problem = "Konsol kanalı: " + e.getClass().getSimpleName();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException | RuntimeException e) {
                    plugin.error(e instanceof ExecutionException ? e.getCause() : e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
    }

    /** Oyuncunun kendi is parcaciginda (Folia'da bolgesi). */
    <T> T near(PlayerData d, Supplier<T> what) throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<T> f = new CompletableFuture<>();
        Sched.player(plugin, d.player, () -> {
            try {
                f.complete(what.get());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(12, TimeUnit.SECONDS);
    }

    /** Oyun verisine dokunan is ana (Folia'da genel) is parcaciginda yapilir. */
    <T> T game(Supplier<T> what) throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<T> f = new CompletableFuture<>();
        Sched.later(plugin, () -> {
            try {
                f.complete(what.get());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        }, 1);
        return f.get(12, TimeUnit.SECONDS);
    }

    /** Kisinin son yazdigi komut parcasi ve bilinen oneriler. */
    private final Map<String, String> typing = new ConcurrentHashMap<>();
    private final Map<String, List<String>> known = new ConcurrentHashMap<>();
    private volatile long knownSince;

    /** Konsol tamamlamasi. Hizli yazan biri her tusta sunucuyu yormasin: duraksayinca bir kez sorulur, sonuc kisa sure saklanir. */
    private JsonArray suggest(String user, String typed) throws InterruptedException, ExecutionException, TimeoutException {
        long now = System.currentTimeMillis();
        if (now - knownSince > 20_000L || known.size() > 200) {
            known.clear();
            knownSince = now;
        }
        List<String> all = known.get(typed);
        if (all == null) {
            typing.put(user, typed);
            Thread.sleep(300);
            if (!typed.equals(typing.get(user))) {
                return new JsonArray();
            }
            all = game(() -> bot.console.complete(typed));
            known.put(typed, all);
        }
        return list(all);
    }

    /** Yetkisine bakilmayan kisi; ozel mesajda uye bilgisi gelmez. */
    private static Who visitor(JsonObject i) {
        JsonObject user = Json.child(Json.child(i, "member"), "user");
        user = Json.text(user, "id").isEmpty() ? Json.child(i, "user") : user;
        Who w = new Who();
        w.id = Json.text(user, "id");
        w.tag = Json.text(user, "username");
        w.name = w.tag;
        return w;
    }

    /** Oyundaki yetkisine bakilmadan: sunucuyu beklemez. */
    private static Who person(JsonObject i) {
        JsonObject member = Json.child(i, "member"), user = Json.child(member, "user");
        Who w = new Who();
        w.id = Json.text(user, "id");
        w.tag = Json.text(user, "username");
        String shown = Json.text(member, "nick");
        w.name = !shown.isEmpty() ? shown : !Json.text(user, "global_name").isEmpty() ? Json.text(user, "global_name") : w.tag;
        long permissions = 0;
        try {
            permissions = Long.parseUnsignedLong(Json.text(member, "permissions"));
        } catch (NumberFormatException ignored) {
            // Yetkisiz sayilir
        }
        w.top = (permissions & 8) != 0;
        for (JsonElement e : Json.list(member, "roles")) {
            w.roles.add(e.getAsString());
        }
        return w;
    }

    /** Eslenmis hesap oyundakiyle ayni yetkili sayilir. */
    Staff.Actor actor(Who who) {
        Links.Link l = bot.links == null ? null : bot.links.of(who.id);
        return Staff.Actor.discord(who.name, who.id, l == null ? null : l.player, who.top, who.top, who.roles);
    }

    private Who who(JsonObject i) throws InterruptedException, ExecutionException, TimeoutException {
        Settings s = plugin.settings();
        Who w = person(i);
        w.rank = w.top ? ADMIN : 0;
        for (String role : w.roles) {
            w.rank = Math.max(w.rank, s.botAdmins.contains(role) ? ADMIN : s.botViewers.contains(role) ? VIEW : 0);
            w.console |= s.consoleRoles.contains(role);
        }
        w.console = s.console && (w.console || w.top);
        Links.Link l = bot.links == null || w.rank == ADMIN ? null : bot.links.of(w.id);
        if (l != null) {
            Object[] may = game(() -> new Object[]{plugin.staff().rank(l.player), plugin.staff().controls(l.player)});
            w.rank = Math.max(w.rank, (Integer) may[0]);
            w.control = (Boolean) may[1];
        }
        return w;
    }

    private JsonArray choices(String action, String extra, String typing, JsonObject options) {
        String key = action.equals("duzey") ? "duzey" : action.equals("koruma") ? "ad" : typing.isEmpty() ? "oyuncu" : typing, typed = Json.text(options, key).toLowerCase(Locale.ROOT);
        List<String> all = new ArrayList<>();
        if (key.equals("duzey")) {
            all.addAll(plugin.levels().keySet());
        } else if (action.equals("kontrol") && key.equals("ad")) {
            plugin.controls().areas().all().forEach(a -> all.add(a.name));
        } else if (action.equals("kontrol") && key.equals("oyuncu") && !extra.equals("baslat")) {
            plugin.controls().active().forEach(c -> all.add(c.name));
        } else if (action.equals("yasak") && extra.equals("kaldir") || action.equals("af")) {
            plugin.bans().list().forEach(b -> all.add(b.address() ? "#" + b.number() : b.name));
        } else if (action.equals("savas") && extra.equals("bitir")) {
            all.add("hepsi");
            plugin.fights().list().forEach(v -> all.add(v.name));
        } else if (action.equals("vpn") && extra.equals("izinkaldir")) {
            all.addAll(plugin.vpn().allowed());
        } else if (action.equals("vpn") && extra.equals("izin")) {
            plugin.vpn().catches().forEach(c -> all.add(c.name));
        } else if (key.equals("konu")) {
            all.addAll(plugin.ticketRules().topics.keySet());
        } else if (action.equals("mute") && extra.equals("kaldir")) {
            plugin.mutes().list().forEach(b -> all.add(b.name));
        } else if (action.equals("vanish") && extra.equals("kapat")) {
            all.addAll(plugin.vanish().names());
        } else if (action.equals("rapor") && !extra.equals("ekle")) {
            all.addAll(plugin.reports().names());
        } else if (key.equals("ad")) {
            for (CheckType t : CheckType.ALL) {
                all.add(t.key());
            }
        } else {
            for (PlayerData d : ranked()) {
                all.add(d.name);
            }
        }
        all.removeIf(s -> !s.toLowerCase(Locale.ROOT).contains(typed));
        return list(all);
    }

    private static JsonArray list(List<String> all) {
        JsonArray out = new JsonArray();
        for (String s : all) {
            if (out.size() < 25 && !s.isEmpty() && s.length() <= 100) {
                out.add(Json.object("name", s, "value", s));
            }
        }
        return out;
    }

    private List<PlayerData> ranked() {
        List<PlayerData> all = new ArrayList<>(plugin.all());
        // Siralama sirasinda puanlar degisebilir: once okunur
        List<double[]> keys = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            keys.add(new double[]{i, all.get(i).totalVl()});
        }
        keys.sort(Comparator.comparingDouble(k -> -k[1]));
        List<PlayerData> out = new ArrayList<>();
        for (double[] k : keys) {
            out.add(all.get((int) k[0]));
        }
        return out;
    }

    private JsonObject window(String action, String player) {
        boolean ban = action.equals("ban");
        JsonObject reason = Json.object("type", 4, "custom_id", "sebep", "label", "Sebep (oyuncu görür)", "style", 1, "required", false, "max_length", 200,
                "value", plugin.messages().plain("komut.varsayilan-sebep"));
        JsonArray rows = new JsonArray();
        if (ban) {
            rows.add(Look.row(Json.object("type", 4, "custom_id", "sure", "label", "Süre: 7d, 12h, 30m (0 = süresiz)", "style", 1, "required", true, "max_length", 20, "value", plugin.banRules().fallback == 0 ? "7d" : Punishments.brief(plugin.banRules().fallback))));
        }
        rows.add(Look.row(reason));
        return Json.object("custom_id", Look.ID + action + "|" + player, "title", Look.cut((ban ? "Yasakla: " : action.equals("uyar") ? "Uyar: " : "Sunucudan at: ") + player, 45), "components", rows);
    }

    // ------------------------------------------------------------------ isler

    private void act(Answer a, Who who, String action, String player, String extra, JsonObject options, int type)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (server.act(a, who, action, player, extra, options)) {
            return;
        }
        Staff staff = plugin.staff();
        Staff.Actor by = actor(who);
        switch (action) {
            case "durum":
                a.message(Look.message(status()));
                return;
            case "oyuncular":
                a.message(Look.message(players()));
                return;
            case "profil":
                profile(a, player);
                return;
            case "gecmis":
                history(a, player, page(extra));
                return;
            case "ozet":
                if (!plugin.log().database()) {
                    a.text("Özet yok", "Veritabanı kapalı.", Look.GRAY);
                    return;
                }
                CompletableFuture<Log.Summary> f = new CompletableFuture<>();
                plugin.log().summary(86_400_000L, f::complete);
                a.message(Look.message(summary(plugin, f.get(12, TimeUnit.SECONDS))));
                return;
            case "yardim":
                a.message(help(Json.text(options, "secim")));
                return;
            case "dosya":
                file(a, player);
                return;
            case "bot":
                a.message(Look.message(bot.health()));
                return;
            case "vpn":
                vpn.act(a, who, extra, player, options);
                return;
            case "savas":
                fights.act(a, who, extra, player);
                return;
            case "itiraz":
                appeals.staff(a, who, player, extra, options);
                return;
            case "itirazlar":
                appeals.list(a, options, player);
                return;
            case "dondur":
                result(a, who, game(() -> staff.freeze(by, player)));
                return;
            case "at":
                result(a, who, game(() -> staff.kick(by, player, Json.text(options, "sebep"))));
                return;
            case "ban": {
                String t = Json.text(options, "sure").trim();
                long ms = t.isEmpty() ? plugin.banRules().fallback : Punishments.length(t);
                if (ms < 0) {
                    a.text("Süre anlaşılamadı", "Örnek: `7d`, `12h`, `30m` ya da süresiz için `0`", Look.GRAY);
                    return;
                }
                result(a, who, game(() -> staff.ban(by, player, ms, Json.text(options, "sebep"))));
                return;
            }
            case "af":
                result(a, who, game(() -> staff.unban(by, player)));
                return;
            case "sifirla":
                result(a, who, game(() -> staff.reset(by, player)));
                return;
            case "muaf": {
                String t = Json.text(options, "sure").trim();
                long ms = t.isEmpty() ? 600_000L : Punishments.duration(t);
                if (ms <= 0 && !t.equals("0") && !t.equalsIgnoreCase("kapat")) {
                    a.text("Süre anlaşılamadı", "Örnek: `10m`, `1h` ya da bitirmek için `0`", Look.GRAY);
                    return;
                }
                result(a, who, game(() -> staff.exempt(by, player, ms)));
                return;
            }
            case "duzey": {
                String n = Checks.name(Json.text(options, "duzey"));
                if (!plugin.levels().containsKey(n)) {
                    a.text("Böyle bir düzey yok", "Seçenekler: " + Look.plain(String.join(", ", plugin.levels().keySet())), Look.GRAY);
                    return;
                }
                String error = game(() -> {
                    try {
                        plugin.level(n);
                        plugin.alerts().staff(plugin.messages().text("duzey.degisti", "duzey", n, "oyuncu", who.name + ", Discord"));
                        return "";
                    } catch (IOException e) {
                        return String.valueOf(e.getMessage());
                    }
                });
                a.text(error.isEmpty() ? "Koruma düzeyi: " + Look.plain(n) : "Değiştirilemedi", error.isEmpty() ? "Yapan: <@" + who.id + ">" : Look.plain(error),
                        error.isEmpty() ? Look.GREEN : Look.GRAY);
                return;
            }
            default:
                a.text("Bilinmeyen işlem", "Botun komutları için `/roseac yardim`", Look.GRAY);
        }
    }

    static int page(String s) {
        try {
            return Math.max(1, Integer.parseInt(s.trim()));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    void result(Answer a, Who who, Staff.Result r) throws IOException {
        a.text(null, (r.ok ? "\u2705 " : "\u274C ") + Look.plain(r.plain()) + (r.ok ? "\nYapan: <@" + who.id + ">" : ""), r.ok ? Look.GREEN : Look.GRAY);
    }

    private void link(Answer a, Who who, String code) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (bot.links == null) {
            a.text("Eşleme kapalı", "Sunucudaki discord-hesaplar.yml dosyası okunamıyor.", Look.GRAY);
            return;
        }
        if (bot.links.tooMany(who.id)) {
            a.text("Çok fazla yanlış kod", "10 dakika sonra yeniden dene.", Look.GRAY);
            return;
        }
        Links.Link l = bot.links.redeem(code, who.id, who.tag);
        if (l == null) {
            a.text("Kod yanlış ya da süresi dolmuş", "Oyunda `/roseac bagla` yazıp yeni kod al.", Look.GRAY);
            return;
        }
        if (l.previous != null) {
            bot.role(l.previous, false);
        }
        bot.role(who.id, true);
        plugin.getLogger().info("Discord hesabı eşlendi: " + l.name + " -> " + who.tag);
        game(() -> {
            Player p = Bukkit.getPlayer(l.player);
            if (p != null) {
                plugin.messages().send(p, "discord.eslesti", "hesap", who.tag);
            }
            return true;
        });
        a.text("Hesabın eşlendi", "Minecraft hesabın: **" + Look.plain(l.name) + "**\nOyundaki RoseAC yetkilerin burada da geçerli.", Look.GREEN);
    }

    // ------------------------------------------------------------------ goruntuler

    private String level() {
        return ChatColor.stripColor(LevelMenu.title(plugin, plugin.checks().level));
    }

    private JsonObject status() {
        JsonObject e = Look.card("durum", "Durum", "", Look.RED);
        Look.field(e, "Koruma düzeyi", Look.plain(level()) + " (" + plugin.activeChecks() + " kontrol)");
        Look.field(e, "TPS", String.format(Locale.ROOT, "%.1f", plugin.health().tps()));
        Look.field(e, "Eklenti yükü", String.format(Locale.ROOT, "%.3f ms/tik", plugin.health().load()));
        Look.field(e, "Oyuncu", String.valueOf(plugin.all().size()));
        Look.field(e, "Bu açılışta işaret", String.valueOf(plugin.violations().total.get()));
        Look.field(e, "Bu açılışta ceza", String.valueOf(plugin.punisher().total.get()));
        if (plugin.settings().onlyAlert) {
            Look.field(e, "Mod", "Yalnızca bildirim");
        }
        Look.footer(e, "RoseAC " + plugin.getDescription().getVersion() + " • " + ClientName.of(ServerVersion.protocol()));
        Look.time(e, System.currentTimeMillis());
        return e;
    }

    private JsonObject players() {
        List<PlayerData> all = ranked();
        StringBuilder b = new StringBuilder();
        for (PlayerData d : all.subList(0, Math.min(25, all.size()))) {
            double vl = d.totalVl();
            b.append(vl >= 10 ? "\uD83D\uDD34" : vl > 0 ? "\uD83D\uDFE1" : "\uD83D\uDFE2").append(" **").append(Look.plain(d.name)).append("** VL ").append(Alerts.number(vl))
                    .append(" • ").append(d.ping()).append(" ms • ").append(ClientName.of(d.protocol)).append(d.frozen ? " • \u2744\uFE0F" : "").append('\n');
        }
        if (all.size() > 25) {
            b.append("ve ").append(all.size() - 25).append(" oyuncu daha");
        }
        return Look.embed("Çevrimiçi: " + all.size(), all.isEmpty() ? "Kimse yok." : b.toString(), Look.RED);
    }

    PlayerData find(String player) {
        for (PlayerData d : plugin.all()) {
            if (d.name.equalsIgnoreCase(player)) {
                return d;
            }
        }
        return null;
    }

    private void profile(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        PlayerData d = find(player);
        if (d == null) {
            file(a, player);
            return;
        }
        List<CheckType> types = new ArrayList<>(Arrays.asList(CheckType.ALL));
        double[] vl = d.vl.clone();
        types.removeIf(t -> d.flags[t.ordinal()] == 0);
        types.sort(Comparator.comparingDouble(t -> -vl[t.ordinal()]));
        StringBuilder b = new StringBuilder();
        for (CheckType t : types.subList(0, Math.min(15, types.size()))) {
            b.append("**").append(t.display()).append("** VL ").append(Alerts.number(vl[t.ordinal()])).append(" (").append(d.flags[t.ordinal()]).append(" işaret)\n");
        }
        JsonObject e = Look.card("profil", Look.plain(d.name), b.length() == 0 ? "Temiz, hiç işaretlenmedi." : b.toString(), b.length() == 0 ? Look.GREEN : Look.RED);
        Look.head(e, plugin.settings(), d.name, d.id.toString());
        Look.field(e, "Toplam VL", Alerts.number(d.totalVl()));
        Look.field(e, "Ping", d.ping() + " ms (ölçülen " + Math.round(Math.max(0, d.transactionPing)) + ")");
        Look.field(e, "CPS", String.valueOf(d.combat.cps()));
        Look.field(e, "Sürüm", ClientName.of(d.protocol));
        Look.field(e, "İstemci", d.brand == null ? "?" : Look.plain(ChatColor.stripColor(d.brand)));
        Look.field(e, "Oturum", Punishments.format(System.currentTimeMillis() - d.joined));
        server.details(e, d);
        if (d.frozen) {
            Look.field(e, "Dondurma", "\u2744\uFE0F Donduruldu");
        }
        a.message(Look.message(e, Look.suspectButtons(d.name), Look.moreButtons(d.name)));
    }

    /** Oyuncunun her seyi tek kartta; cevrimdisi oyuncuda da calisir. */
    private void file(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (!Staff.valid(player)) {
            a.text(player.isEmpty() ? "Eşlenmiş hesap yok" : "Böyle bir ad olamaz", player.isEmpty() ? "Bu kişi Discord hesabını oyuna bağlamamış (oyunda `/roseac bagla`)." : "", Look.GRAY);
            return;
        }
        PlayerData d = find(player);
        Ban ban = plugin.bans().of(player), mute = plugin.mutes().of(player);
        String name = d != null ? d.name : ban != null ? ban.name : mute != null ? mute.name : player;
        CompletableFuture<List<Log.Mark>> marks = new CompletableFuture<>();
        CompletableFuture<List<Log.Group>> groups = new CompletableFuture<>();
        CompletableFuture<List<Appeals.Appeal>> cases = new CompletableFuture<>();
        plugin.log().marks(name, 500, marks::complete);
        plugin.log().groups(name, groups::complete);
        plugin.bans().appeals.list(name, false, 50, cases::complete);
        List<Log.Mark> all = marks.get(12, TimeUnit.SECONDS);
        List<Log.Group> checks = groups.get(12, TimeUnit.SECONDS);
        List<Appeals.Appeal> appeals = cases.get(12, TimeUnit.SECONDS);
        JsonObject e = Look.card("dosya", "\uD83D\uDDC2\uFE0F " + Look.plain(name), d == null ? "\u26AB Çevrimdışı" : "\uD83D\uDFE2 Oyunda, VL " + Alerts.number(d.totalVl()) + ", " + d.ping() + " ms", ban != null ? Look.RED : mute != null || !all.isEmpty() ? Look.AMBER : Look.GREEN);
        Look.head(e, plugin.settings(), name, d != null ? d.id.toString() : ban != null && ban.known() ? ban.uuid : "");
        Look.wide(e, "Ban", ban == null ? "Yok" : "\uD83D\uDD28 " + Look.plain(Look.cut(ban.reason, 300)) + " (" + Look.plain(ban.by) + ", " + (ban.until == 0 ? "süresiz" : "bitiş <t:" + ban.until / 1000 + ":R>") + ")");
        Look.wide(e, "Mute", mute == null ? "Yok" : "\uD83D\uDD07 " + Look.plain(Look.cut(mute.reason, 300)) + " (" + (mute.until == 0 ? "süresiz" : "bitiş <t:" + mute.until / 1000 + ":R>") + ")");
        int bans = 0, mutes = 0, warns = 0, kicks = 0, notes = 0;
        for (Log.Mark m : all) {
            bans += m.kind.contains("ban") ? 1 : 0;
            mutes += m.kind.equals("mute") || m.kind.equals("oto-mute") ? 1 : 0;
            warns += m.kind.equals("uyari") ? 1 : 0;
            kicks += m.kind.contains("kick") ? 1 : 0;
            notes += m.kind.equals("not") ? 1 : 0;
        }
        Look.field(e, "Sicil", !plugin.log().database() ? "Veritabanı kapalı" : bans + " ban, " + mutes + " mute\n" + warns + " uyarı, " + kicks + " atma\n" + notes + " not");
        StringBuilder top = new StringBuilder();
        int flags = 0;
        for (Log.Group g : checks) {
            flags += g.count;
        }
        for (Log.Group g : checks.subList(0, Math.min(3, checks.size()))) {
            top.append('\n').append(Look.plain(g.check)).append(" x").append(g.count);
        }
        Look.field(e, "İhlal", flags == 0 ? "Yok" : flags + " kayıt" + top);
        Vpn.Catch caught = plugin.vpn().of(name);
        Look.field(e, "VPN", caught == null ? "Yakalanmadı" + (plugin.vpn().allowed(name) ? " (izinli)" : "") : ChatColor.stripColor(plugin.vpn().kind(caught.kind)) + ", " + VpnDesk.flag(caught.country) + "\n<t:" + caught.time / 1000 + ":R>");
        if (appeals != null && !appeals.isEmpty()) {
            Appeals.Appeal last = appeals.get(0);
            Look.field(e, "Ban itirazı", appeals.size() + " kez, son: #" + last.id + " " + AppealDesk.label(last.status));
        }
        StringBuilder help = new StringBuilder();
        for (Tickets.Ticket t : tickets.all()) {
            if (t.name.equalsIgnoreCase(name) || t.target.equalsIgnoreCase(name)) {
                help.append(t.name.equalsIgnoreCase(name) ? "" : "Şikayet edildi: ").append("<#").append(t.channel).append(">\n");
            }
        }
        if (help.length() > 0) {
            Look.field(e, "Açık destek talebi", help.toString());
        }
        Links.Link l = bot.links == null || d == null ? null : bot.links.of(d.id);
        l = l == null && bot.links != null ? bot.links.named(name) : l;
        if (l != null) {
            Look.field(e, "Discord", "<@" + l.discord + ">");
        }
        if (!all.isEmpty()) {
            Log.Mark m = all.get(0);
            Look.wide(e, "Son kayıt", "<t:" + m.time / 1000 + ":R> **" + Look.plain(m.kind.replace("yetkili-", "")) + "** " + Look.plain(Look.cut(String.valueOf(m.reason), 200)) + " (" + Look.plain(String.valueOf(m.by)) + ")");
        }
        Look.time(e, System.currentTimeMillis());
        JsonObject look = Look.row(Look.button(Look.GRAY_BUTTON, "Sicil", "\uD83D\uDDC2\uFE0F", "sicil|" + name), Look.button(Look.GRAY_BUTTON, "İhlaller", "\uD83D\uDCDC", "gecmis|" + name),
                Look.button(Look.GRAY_BUTTON, "Yasak geçmişi", "\uD83D\uDD28", "yasak|" + name + "|bilgi"), Look.button(Look.GRAY_BUTTON, "Mute geçmişi", "\uD83D\uDD07", "mute|" + name + "|bilgi"));
        List<Object> act = new ArrayList<>();
        if (d != null) {
            act.add(Look.button(Look.BLUE_BUTTON, "Profil", "\uD83D\uDC64", "profil|" + name));
        }
        act.add(ban != null ? Look.button(Look.GREEN_BUTTON, "Affet", "\uD83D\uDD4A\uFE0F", "af|" + (ban.address() ? "#" + ban.number() : name)) : Look.button(Look.RED_BUTTON, "Yasakla", "\uD83D\uDD28", "ban|" + name));
        if (mute != null) {
            act.add(Look.button(Look.GREEN_BUTTON, "Susturmayı kaldır", "\uD83D\uDD0A", "unmute|" + name));
        }
        a.message(Look.message(e, look, Look.row(act.toArray())));
    }

    private void history(Answer a, String player, int page) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (!plugin.log().database()) {
            a.text("Geçmiş yok", "Veritabanı kapalı.", Look.GRAY);
            return;
        }
        CompletableFuture<Log.Page> f = new CompletableFuture<>();
        plugin.log().history(player, page, PAGE, f::complete);
        Log.Page p = f.get(12, TimeUnit.SECONDS);
        if (p.rows.isEmpty()) {
            a.text(Look.plain(player), "Kayıtlı ihlal yok.", Look.GREEN);
            return;
        }
        StringBuilder b = new StringBuilder();
        for (Log.Row r : p.rows) {
            b.append("<t:").append(r.time / 1000).append(":f> **").append(Look.plain(r.check)).append("** VL ").append(Alerts.number(r.vl)).append('\n')
                    .append(Look.code(Look.cut(r.detail == null ? "" : r.detail, 120))).append('\n');
        }
        JsonObject e = Look.embed(Look.plain(player) + " ihlal geçmişi", b.toString(), Look.RED);
        Look.footer(e, "Sayfa " + p.page + "/" + p.pages);
        JsonArray turn = new JsonArray();
        if (p.page > 1) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Önceki", "\u25C0\uFE0F", "gecmis|" + player + "|" + (p.page - 1)));
        }
        if (p.page < p.pages) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Sonraki", "\u25B6\uFE0F", "gecmis|" + player + "|" + (p.page + 1)));
        }
        a.message(turn.size() == 0 ? Look.message(e) : Look.message(e, Json.object("type", 1, "components", turn)));
    }

    /** @param s null: veritabani kapali */
    static JsonObject summary(RoseAC plugin, Log.Summary s) {
        if (s == null) {
            return Look.card("ozet", "Son 24 saat", "Kayıtlar okunamadı.", Look.GRAY);
        }
        JsonObject e = Look.card("ozet", "\uD83D\uDCCA Son 24 saat", s.violations == 0 && s.punishments == 0 ? "Tertemiz bir gün: hiç işaret yok." : "", Look.RED);
        Look.field(e, "İşaret", String.valueOf(s.violations));
        Look.field(e, "Şüpheli oyuncu", String.valueOf(s.players));
        Look.field(e, "Ceza", String.valueOf(s.punishments));
        Function<Map<String, Integer>, String> list = m -> {
            StringBuilder b = new StringBuilder();
            for (Map.Entry<String, Integer> x : m.entrySet()) {
                b.append(Look.plain(String.valueOf(x.getKey()))).append(": ").append(x.getValue()).append('\n');
            }
            return b.toString();
        };
        if (!s.topPlayers.isEmpty()) {
            Look.field(e, "En çok işaretlenen", list.apply(s.topPlayers));
            Look.field(e, "En çok çalışan koruma", list.apply(s.topChecks));
        }
        if (!s.kinds.isEmpty()) {
            Look.field(e, "Cezalar", list.apply(s.kinds));
        }
        Look.footer(e, "Şu an: düzey " + plugin.checks().level + ", TPS " + String.format(Locale.ROOT, "%.1f", plugin.health().tps()));
        Look.time(e, System.currentTimeMillis());
        return e;
    }

    /** Raporlanan oyuncunun karti. @param by inceleyen; yoksa bos */
    static JsonObject report(Settings s, Suspect p, String by) {
        JsonObject e = card(s, p, by.isEmpty() ? "\uD83D\uDD34 Açık" : "\uD83D\uDC40 İnceleyen: " + Look.plain(by), by.isEmpty() ? Look.RED : Look.AMBER);
        // Dugme kimligi en fazla 32 harf tasir: tireler atilir
        String id = "rapor|" + p.id.replace("-", "") + "|";
        return Look.message(e, Look.row(Look.button(Look.BLUE_BUTTON, "Üstlen", "\uD83D\uDC40", id + "ustlen"), Look.button(Look.GREEN_BUTTON, "Haklı", "\u2705", id + "hakli"),
                Look.button(Look.GRAY_BUTTON, "Asılsız", "\u274C", id + "asilsiz"), Look.button(Look.RED_BUTTON, "Kontrole al", "\uD83D\uDD0E", "kontrol|" + p.name + "|baslat")),
                Look.suspectButtons(p.name));
    }

    static JsonObject closed(Settings s, Suspect p, Reports.End end, String by) {
        String how = end == Reports.End.HAKLI ? "\u2705 Haklı bulundu: " : end == Reports.End.ASILSIZ ? "\u274C Asılsız bulundu: "
                : end == Reports.End.TEMIZ ? "\u2705 Kontrol edildi, temiz: " : "\uD83D\uDD28 Kontrol edildi, yasaklandı: ";
        return Look.message(card(s, p, how + Look.plain(by) + "\nRaporları silindi.", end.right() ? Look.GREEN : Look.GRAY));
    }

    private static JsonObject card(Settings s, Suspect p, String state, int color) {
        StringBuilder b = new StringBuilder(state).append("\n\n");
        List<Report> shown = Reports.latest(p, 10);
        for (Report r : shown) {
            b.append("\u2022 **").append(Look.plain(r.reason)).append("** (").append(Look.plain(r.reporter)).append(", <t:").append(r.time / 1000).append(":R>)\n");
        }
        if (p.count > shown.size()) {
            b.append("ve ").append(p.count - shown.size()).append(" rapor daha\n");
        }
        JsonObject e = Look.card("rapor", "Rapor: " + Look.plain(p.name), b.toString(), color);
        Look.head(e, s, p.name, p.id);
        Look.field(e, "Toplam", p.count + " rapor (" + p.people + " kişi)");
        Look.field(e, "Son konum", Look.plain(p.reports.get(0).place));
        Look.field(e, "O andaki ölçüm", Look.plain(p.reports.get(0).facts));
        Look.time(e, p.last);
        return e;
    }

    /** Yardim konulari: kimlik, simge, ad, metin. */
    private static final String[][] TOPICS = {
            {"genel", "\uD83D\uDCD6", "Başlangıç", "Aşağıdaki listeden konu seç.\n\n**En çok kullanılanlar**\n`/roseac dosya` oyuncunun her şeyi tek kartta\n`/roseac durum` TPS, yük, koruma düzeyi\n`/roseac oyuncular` en şüpheli en üstte\n"
                    + "`/yonet bot` botun kanalları ve sorunları\n\nUyarıların altındaki düğmeler aynı işleri tek tıkla yapar. Birine sağ tıkla > Uygulamalar > **" + MENU + "**: eşlenmiş hesabının dosyası açılır."},
            {"bakma", "\uD83D\uDD0D", "Oyuncuya bakma", "İzleyici ve yetkili kullanır.\n\n`/roseac dosya` ban, mute, sicil, ihlal, VPN, itiraz; çevrimdışı da olur\n`/roseac profil` şu anki durumu\n`/roseac gecmis` kayıtlı ihlalleri\n`/roseac sicil` cezaları, uyarıları, notları\n"
                    + "`/roseac envanter` üstündekiler\n`/roseac ozet` son 24 saat\n`/roseac grafik` oyuncu ve TPS grafiği\n`/roseac raporlar` raporlanan oyuncular\n`/yonet bilgi` bellek, dünyalar, eklentiler"},
            {"ceza", "\uD83D\uDD28", "Ceza verme", "Yetkili kullanır.\n\n`/yasak ver`, `kaldir`, `ip`, `liste`, `bilgi`\n`/mute ver`, `kaldir`, `liste`, `bilgi`\n`/roseac at`, `uyar`, `not`, `dondur`\n`/roseac temiz` yanlış uyarı: puanlarını siler\n`/roseac sifirla` ihlal puanlarını sıfırlar\n`/roseac muaf` geçici muafiyet"},
            {"itiraz", "\u2696\uFE0F", "Ban itirazları", "**Oyuncu:** `/itiraz yaz` ya da itiraz kanalındaki düğme. Kod, yasaklı hesapla oyuna girmeyi deneyince ekranda çıkar. `/itiraz durum` sonucu gösterir.\n\n"
                    + "**Yetkili:** kart yetkili kanalına düşer.\n**Kabul et** banı kaldırır\n**Süreyi kısalt** yeni süre verir\n**Reddet** sebebini oyuncuya yazar\n**Soru sor** oyuncuya özel mesaj atar, cevabı karta düşer\n\n`/itirazlar` bekleyenler ve sonuçlananlar\nAyarlar: config.yml > `discord.itiraz`"},
            {"destek", "\uD83C\uDFAB", "Destek talepleri", "**Oyuncu:** listeden konusunu seçer, formu doldurur; yalnızca kendisinin ve yetkililerin gördüğü kanal açılır. Oyundan da `/destek` ile açabilir.\n\n"
                    + "**Yetkili:** kanala yaz, oyuncu oyundaysa orada da görür.\n**Üstlen** seninle ilgilendiğini gösterir\n**Kapat** dökümü kaydeder, kanalı siler\n`/destek ekle`, `cikar` birini talebe alır\n`/destek liste`, `puan`\n\n"
                    + "**Kurulum:** `/destek panel` listeyi bulunduğun kanala koyar, `/destek rol` görecek rolleri, `/destek kanal` kategoriyi ve kayıt kanalını ayarlar."},
            {"vpn", "\uD83D\uDEF0\uFE0F", "VPN engeli", "`/vpn durum` mod ve son yakalananlar\n`/vpn bak` oyundaki oyuncunun bağlantı türü\n`/vpn izin`, `izinkaldir` güvendiğin oyuncu VPN ile girebilsin\n`/vpn mod` engelle, uyar ya da kapat\n\nEngellenen her girişin kartında **VPN izni ver** düğmesi var. Ayarlar: vpn.yml"},
            {"savas", "\u2694\uFE0F", "Savaş (combat log)", "`/savas liste` şu an kimler savaşta\n`/savas bak` oyuncu kaç kez kaçmış\n`/savas bitir` savaştan çıkarır\n\nSavaşırken oyundan çıkan ölür ve buraya kart düşer. Ayarlar: savas.yml"},
            {"kontrol", "\uD83D\uDD0E", "Rapor ve hile kontrolü", "`/rapor ekle`, `liste`, `goster`, `ustlen`, `hakli`, `asilsiz`\n\n`/kontrol baslat` oyuncuyu kontrole al (oyunda olman gerekmez)\n`/kontrol liste`, `mesaj`, `kod`, `sure`, `izin`, `temiz`, `ban`, `iptal`\n`/kontrol alan` alanları kurar, `istatistik` kim kaç kontrol yaptı"},
            {"sunucu", "\uD83D\uDDA5\uFE0F", "Sunucu yönetimi", "`/yonet bakim`, `kapat`, `kapatma-iptal`, `beyazliste`, `yenihesap`\n`/yonet sohbet` kilitle, yavaşlat, temizle\n`/yonet banlar`, `yetkilikontrol`, `bot`\n`/roseac duyuru`, `mesaj`, `yenile`\n`/roseac duzey` basit, orta, zor\n`/roseac koruma` tek tek korumalar\n"
                    + "`/vanish liste`, `ac`, `kapat`\n\n`/konsol` komut çalıştırır, çıktısını gösterir (konsol rolü)"},
            {"hesap", "\uD83D\uDD17", "Hesap eşleme", "Oyunda `/roseac bagla` yaz, çıkan kodu burada `/bagla` ile gir. Oyundaki RoseAC yetkin burada da geçerli olur.\n\n`/sunucu` sunucu durumu, herkese açık olabilir"}};

    private static JsonObject help(String topic) {
        String[] now = TOPICS[0];
        JsonArray options = new JsonArray();
        for (String[] t : TOPICS) {
            now = t[0].equals(topic) ? t : now;
        }
        for (String[] t : TOPICS) {
            options.add(Json.object("label", t[2], "value", t[0], "emoji", Json.object("name", t[1]), "default", t == now));
        }
        return Look.message(Look.card("yardim", now[1] + " " + now[2], now[3], Look.RED), Look.row(Json.object("type", 3, "custom_id", Look.ID + "yardim|-", "placeholder", "Konu seç", "options", options)));
    }
}
