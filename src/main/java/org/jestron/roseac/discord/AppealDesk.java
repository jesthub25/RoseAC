package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Appeals;
import org.jestron.roseac.violation.Appeals.Appeal;
import org.jestron.roseac.violation.Appeals.Outcome;
import org.jestron.roseac.violation.Appeals.Status;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Staff;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/** Ban itirazlari: oyuncunun formu, yetkilinin karti ve ikisi arasindaki yazisma. */
final class AppealDesk {

    /** Yetki istemeyen, oyuncularin yaptigi isler. */
    static final List<String> VISITOR = Arrays.asList("yaz", "durum", "cevapla", "gonder", "cevap");
    /** Yetkili dugmeleri; once pencere acarlar. */
    static final List<String> STAFF = Arrays.asList("kabul", "ret", "kisalt", "sor");
    private static final int WRONG = 5;

    private static final class Tries {
        int wrong;
        long until;
    }

    private final Bot bot;
    private final RoseAC plugin;
    private final Desk desk;
    private final Map<String, Tries> tries = new HashMap<>();

    AppealDesk(Bot bot, Desk desk) {
        this.bot = bot;
        this.plugin = bot.plugin;
        this.desk = desk;
    }

    static JsonArray commands() {
        return Json.array(
                Desk.sub("yaz", "Banına itiraz et; oyuna girmeyi deneyince çıkan kod gerekir"),
                Desk.sub("durum", "İtirazın ne durumda, yetkilinin sorusu var mı"));
    }

    static JsonArray listCommands() {
        return Json.array(Desk.pick("durum", "Hangileri", false, "Bekleyenler", "acik", "Karara bağlananlar", "biten"), Desk.option(3, "oyuncu", "Yalnızca bu oyuncununkiler", false, false));
    }

    private Appeals appeals() {
        return plugin.bans().appeals;
    }

    private static <T> T wait(Consumer<Consumer<T>> work) throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<T> f = new CompletableFuture<>();
        work.accept(f::complete);
        return f.get(12, TimeUnit.SECONDS);
    }

    private static JsonObject input(String id, String label, boolean large, boolean required, int max, String hint) {
        JsonObject o = Json.object("type", 4, "custom_id", id, "label", label, "style", large ? 2 : 1, "required", required, "max_length", max);
        if (!hint.isEmpty()) {
            o.addProperty("placeholder", hint);
        }
        return Look.row(o);
    }

    private static JsonObject window(String id, String title, Object... rows) {
        return Json.object("custom_id", Look.ID + "itiraz|" + id, "title", Look.cut(title, 45), "components", Json.array(rows));
    }

    // ------------------------------------------------------------------ oyuncu

    /** Oyuncularin gordugu kalici ileti. */
    JsonObject panel() {
        String invite = plugin.settings().panelAddress;
        JsonObject e = Look.card("itiraz-liste", "\u2696\uFE0F Ban itirazı", "Haksız yere yasaklandığını düşünüyorsan buradan itiraz edebilirsin.\n\n"
                + "**1.** Yasaklı hesabınla oyuna girmeyi dene" + (invite.isEmpty() ? "" : " (" + Look.code(invite) + ")") + ". Ekranda **itiraz kodun** yazar.\n"
                + "**2.** Aşağıdaki **İtiraz et** düğmesine bas, kodu ve açıklamanı yaz.\n"
                + "**3.** Yetkili inceler, sonucu bot sana özel mesajla yazar. Özel mesajların kapalıysa **İtirazımın durumu** düğmesine bas.\n\n"
                + "Ekran görüntüsü ya da video bağlantısı eklersen incelemesi kolaylaşır.", Look.RED);
        return Look.message(e, Look.row(Look.button(Look.BLUE_BUTTON, "İtiraz et", "\u2696\uFE0F", "itiraz|-|yaz"), Look.button(Look.GRAY_BUTTON, "İtirazımın durumu", "\uD83D\uDD0D", "itiraz|-|durum")));
    }

    private static JsonObject form() {
        return window("-|gonder", "Ban itirazı", input("kod", "İtiraz kodu (oyuna girmeyi deneyince çıkar)", false, true, 12, "Örnek: K7M2QXA"),
                input("metin", "Neden kaldırılmalı? Ne olduğunu anlat", true, true, 1500, ""), input("ek", "Kanıt bağlantısı (isteğe bağlı)", false, false, 500, "Video ya da ekran görüntüsü adresi"));
    }

    /** Pencere acan isler; ertelenemez. */
    void window(Answer a, String id, String what) throws IOException {
        if (what.equals("yaz")) {
            if (closed(a)) {
                return;
            }
            a.modal(form());
        } else if (what.equals("cevapla")) {
            a.modal(window(id + "|cevap", "Yetkiliye cevap ver", input("metin", "Cevabın", true, true, 1000, "")));
        } else if (what.equals("kabul")) {
            a.modal(window(id + "|kabul", "İtirazı kabul et, banı kaldır", input("not", "Oyuncuya not (isteğe bağlı)", true, false, 400, "")));
        } else if (what.equals("ret")) {
            a.modal(window(id + "|ret", "İtirazı reddet", input("not", "Sebep (oyuncu görür)", true, true, 400, "")));
        } else if (what.equals("kisalt")) {
            a.modal(window(id + "|kisalt", "Banı kısalt", input("sure", "Bundan sonra kalacak süre: 3d, 12h, 1w", false, true, 20, "3d"), input("not", "Oyuncuya not (isteğe bağlı)", true, false, 400, "")));
        } else {
            a.modal(window(id + "|sor", "Oyuncuya soru sor", input("not", "Sorun (özel mesajla gider)", true, true, 1000, "")));
        }
    }

    /** Itiraz alinamiyorsa nedenini yazar. */
    private boolean closed(Answer a) throws IOException {
        if (!plugin.settings().appeals) {
            a.text("İtirazlar kapalı", "Bu sunucu şu an Discord'dan itiraz almıyor.", Look.GRAY);
            return true;
        }
        if (plugin.staff().foreign()) {
            a.text("İtiraz alınamıyor", "Banlar başka bir eklentide tutulduğu için itiraz kodu üretilemiyor. Yetkililere yaz.", Look.GRAY);
            return true;
        }
        return false;
    }

    /** @return bu kisi cok fazla yanlis kod denedi mi */
    private synchronized boolean tooMany(String user) {
        long now = System.currentTimeMillis();
        tries.values().removeIf(t -> t.until < now);
        Tries t = tries.get(user);
        return t != null && t.wrong >= WRONG;
    }

    private synchronized void wrong(String user) {
        Tries t = tries.computeIfAbsent(user, k -> new Tries());
        t.wrong++;
        t.until = System.currentTimeMillis() + 600_000L;
    }

    void visitor(Answer a, Desk.Who who, String id, String what, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        switch (what) {
            case "gonder":
                if (!closed(a)) {
                    submit(a, who, options);
                }
                return;
            case "cevap":
                reply(a, who, id, Json.text(options, "metin").trim());
                return;
            default:
                mine(a, who);
        }
    }

    private void submit(Answer a, Desk.Who who, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (tooMany(who.id)) {
            a.text("Çok fazla yanlış kod", "10 dakika sonra yeniden dene. Kod, yasaklı hesapla oyuna girmeyi deneyince ekranda yazar.", Look.GRAY);
            return;
        }
        if (!appeals().ready()) {
            a.text("Şu an itiraz alınamıyor", "Veritabanına ulaşılamıyor, birazdan yeniden dene.", Look.GRAY);
            return;
        }
        Ban b = appeals().find(Json.text(options, "kod"));
        if (b == null) {
            wrong(who.id);
            a.text("Kod bulunamadı", "Yasaklı hesabınla oyuna girmeyi dene, ekrandaki itiraz kodunu aynen yaz. Banın bittiyse ya da değiştiyse eski kod geçmez.", Look.GRAY);
            return;
        }
        Settings s = plugin.settings();
        String text = Json.text(options, "metin").trim(), proof = Json.text(options, "ek").trim();
        if (text.length() < 10) {
            a.text("Biraz daha anlat", "Ne olduğunu en az bir cümleyle yazmalısın.", Look.GRAY);
            return;
        }
        Outcome o = AppealDesk.<Outcome>wait(r -> appeals().open(b, who.id, who.tag, text, proof, s.appealWait, s.appealAgain, s.appealLimit, r));
        switch (o.why) {
            case TAMAM:
                break;
            case ACIK_VAR:
                a.message(Look.message(Look.embed("Zaten bekleyen itirazın var", "#" + o.appeal.id + " numaralı itirazın inceleniyor, <t:" + o.appeal.time / 1000 + ":R> gönderildi.", Look.AMBER)));
                return;
            case ERKEN:
                a.text("Henüz itiraz edemezsin", "<t:" + o.when / 1000 + ":R> yeniden deneyebilirsin."
                        + (o.appeal == null || o.appeal.answer.isEmpty() ? "" : "\nSon itirazının cevabı: " + Look.plain(o.appeal.answer)), Look.GRAY);
                return;
            case HAK_BITTI:
                a.text("İtiraz hakkın bitti", "Bu ban için en çok " + s.appealLimit + " kez itiraz edilebiliyor.", Look.GRAY);
                return;
            case COK_ITIRAZ:
                a.text("Çok fazla açık itirazın var", "Önce bekleyenlerin sonuçlanmalı.", Look.GRAY);
                return;
            case KALKTI:
                a.text("Bu ban artık yok", "Oyuna girebilirsin.", Look.GREEN);
                return;
            default:
                a.text("İtiraz kaydedilemedi", "Veritabanına ulaşılamıyor, birazdan yeniden dene.", Look.GRAY);
                return;
        }
        Appeal x = o.appeal;
        a.message(Look.message(Look.embed("\u2705 İtirazın alındı: #" + x.id, "Yetkililer inceleyecek. Sonuç sana özel mesajla gelir; gelmezse `/itiraz durum` yaz.", Look.GREEN)));
        plugin.alerts().staff(plugin.messages().text("itiraz.geldi", "oyuncu", x.name, "no", x.id, "sebep", x.reason, "hesap", x.account));
        card(x, true);
    }

    private void mine(Answer a, Desk.Who who) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        List<Appeal> all = AppealDesk.<List<Appeal>>wait(r -> appeals().mine(who.id, r));
        if (all == null) {
            a.text("İtirazlar okunamadı", "Veritabanına ulaşılamıyor, birazdan yeniden dene.", Look.GRAY);
            return;
        }
        List<Object> buttons = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        for (Appeal x : all) {
            b.append(icon(x.status)).append(" **#").append(x.id).append(" ").append(Look.plain(x.name)).append("**: ").append(label(x.status)).append(" (<t:").append((x.open() ? x.time : x.closed) / 1000).append(":R>)\n");
            if (!x.answer.isEmpty()) {
                b.append("> ").append(Look.plain(x.answer)).append('\n');
            }
            if (x.asked()) {
                String[] talk = x.talk.split("\n");
                b.append("\uD83D\uDCAC Yetkilinin sorusu: **").append(Look.plain(talk[talk.length - 1].split("\t", 3)[2])).append("**\n");
                if (buttons.size() < 4) {
                    buttons.add(Look.button(Look.BLUE_BUTTON, "Cevapla (#" + x.id + ")", "\uD83D\uDCAC", "itiraz|" + x.id + "|cevapla"));
                }
            }
        }
        buttons.add(Look.button(Look.GRAY_BUTTON, "İtiraz et", "\u2696\uFE0F", "itiraz|-|yaz"));
        a.message(Look.message(Look.embed("İtirazların", all.isEmpty() ? "Hiç itirazın yok." : b.toString(), all.isEmpty() ? Look.GRAY : Look.RED), Look.row(buttons.toArray())));
    }

    private void reply(Answer a, Desk.Who who, String id, String text) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Appeal x = text.isEmpty() ? null : AppealDesk.<Appeal>wait(r -> appeals().say(number(id), who.id, false, who.tag, text, r));
        if (x == null) {
            a.text("Cevap gönderilemedi", "Bu itiraz sonuçlanmış olabilir. `/itiraz durum` ile bak.", Look.GRAY);
            return;
        }
        a.text("\u2705 Cevabın yetkililere iletildi", "", Look.GREEN);
        card(x, false);
        ping(x, "\uD83D\uDCAC **" + Look.plain(x.name) + "** cevap verdi: " + Look.plain(Look.cut(text, 900)));
    }

    // ------------------------------------------------------------------ yetkili

    static long number(String s) {
        return s.matches("\\d{1,18}") ? Long.parseLong(s) : 0;
    }

    void staff(Answer a, Desk.Who who, String id, String what, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Staff.Actor by = new Staff.Actor(who.name, who.top);
        String note = Json.text(options, "not").trim();
        Appeal x = AppealDesk.<Appeal>wait(r -> appeals().get(number(id), r));
        if (x == null) {
            a.text("İtiraz bulunamadı", "", Look.GRAY);
            return;
        }
        if (!x.open()) {
            decided(a, x);
            return;
        }
        if (what.equals("sor")) {
            Appeal now = AppealDesk.<Appeal>wait(r -> appeals().say(x.id, null, true, by.name(), note, r));
            if (now == null) {
                a.text("Soru gönderilemedi", "İtiraz bu arada sonuçlanmış ya da yazışma çok uzamış olabilir.", Look.GRAY);
                return;
            }
            boolean sent = bot.whisper(x.user, Look.message(Look.embed("\uD83D\uDCAC İtirazın hakkında bir soru (#" + x.id + ")", Look.plain(note), Look.AMBER),
                    Look.row(Look.button(Look.BLUE_BUTTON, "Cevapla", "\uD83D\uDCAC", "itiraz|" + x.id + "|cevapla"))));
            a.text("Soru " + (sent ? "gönderildi" : "kaydedildi"), sent ? "" : "Oyuncunun özel mesajları kapalı. `/itiraz durum` yazınca görecek.", sent ? Look.GREEN : Look.AMBER);
            card(now, false);
            return;
        }
        Ban ban = null;
        for (Ban b : plugin.bans().list()) {
            ban = b.number() == x.ban ? b : ban;
        }
        long ms = 0;
        if (what.equals("kisalt")) {
            ms = Punishments.length(Json.text(options, "sure").trim());
            long left = ban == null ? 0 : ban.left(System.currentTimeMillis());
            if (ms <= 0) {
                a.text("Süre anlaşılamadı", "Örnek: `3d`, `12h`, `1w`", Look.GRAY);
                return;
            }
            if (ban == null || ban.address()) {
                a.text("Süre değiştirilemedi", ban == null ? "Bu ban artık yok." : "IP banının süresi buradan değişmez, kabul edip yeniden verebilirsin.", Look.GRAY);
                return;
            }
            if (left > 0 && ms >= left) {
                a.text("Bu, kalan süreden kısa değil", "Kalan: " + Punishments.format(left), Look.GRAY);
                return;
            }
        }
        Status to = what.equals("kabul") ? Status.KABUL : what.equals("kisalt") ? Status.KISALTILDI : Status.RET;
        Appeal done = AppealDesk.<Appeal>wait(r -> appeals().decide(x.id, to, by.name(), note, r));
        if (done == null) {
            Appeal now = AppealDesk.<Appeal>wait(r -> appeals().get(x.id, r));
            if (now == null || now.open()) {
                a.text("Karar kaydedilemedi", "Veritabanına ulaşılamıyor, birazdan yeniden dene.", Look.GRAY);
            } else {
                decided(a, now);
            }
            return;
        }
        String result = "";
        if (to == Status.RET) {
            plugin.log().remark(x.name, x.uuid, by.name(), "Ban itirazı #" + x.id + " reddedildi" + (note.isEmpty() ? "" : ": " + note));
        } else {
            long length = ms;
            Ban target = ban;
            Staff.Result r;
            try {
                r = desk.game(() -> to == Status.KABUL ? plugin.staff().unban(by, "#" + x.ban, "Ban itirazı #" + x.id + " kabul edildi" + (note.isEmpty() ? "" : ": " + note))
                        : plugin.staff().ban(by, target.name, length, target.reason));
            } catch (TimeoutException e) {
                // Is sirada, sunucu rahatlayinca yapilir
                r = null;
            } catch (ExecutionException | RuntimeException e) {
                appeals().reopen(x.id);
                throw e;
            }
            if (r != null && !r.ok) {
                if (to == Status.KISALTILDI) {
                    appeals().reopen(x.id);
                    a.text("Yapılamadı", Look.plain(r.plain()), Look.GRAY);
                    return;
                }
                result = "\nBan bu arada zaten kalkmış.";
            } else if (r == null) {
                result = "\nSunucu yoğun, birazdan uygulanacak.";
            }
        }
        if (to == Status.KISALTILDI) {
            done.until = System.currentTimeMillis() + ms;
        }
        boolean sent = tell(done);
        a.text(icon(to) + " İtiraz #" + x.id + ": " + label(to), "Yapan: <@" + who.id + ">" + result + (sent ? "" : "\nOyuncunun özel mesajları kapalı, sonucu `/itiraz durum` ile görecek."), to == Status.RET ? Look.GRAY : Look.GREEN);
        card(done, false);
    }

    private void decided(Answer a, Appeal x) throws IOException {
        a.text("Bu itiraz zaten sonuçlandı", icon(x.status) + " " + label(x.status) + (x.by.isEmpty() ? "" : ", yapan: " + Look.plain(x.by)), Look.GRAY);
        card(x, false);
    }

    void list(Answer a, JsonObject options, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        boolean open = !Json.text(options, "durum").equals("biten");
        List<Appeal> all = AppealDesk.<List<Appeal>>wait(r -> appeals().list(player, open, 20, r));
        if (all == null) {
            a.text("İtirazlar okunamadı", "Veritabanına ulaşılamıyor.", Look.GRAY);
            return;
        }
        StringBuilder b = new StringBuilder();
        for (Appeal x : all) {
            String line = icon(x.status) + " **#" + x.id + " " + Look.plain(x.name) + "** " + Look.plain(Look.cut(x.reason, 60)) + " (<t:" + (x.open() ? x.time : x.closed) / 1000 + ":R>)"
                    + (x.open() ? "" : " " + Look.plain(x.by)) + (x.message.isEmpty() ? "" : " [karta git](https://discord.com/channels/" + bot.guild + "/" + x.message + ")") + "\n";
            if (b.length() + line.length() < 3900) {
                b.append(line);
            }
        }
        a.message(Look.message(Look.embed(open ? "Bekleyen itirazlar" : "Sonuçlanan itirazlar", all.isEmpty() ? open ? "Bekleyen itiraz yok." : "Kayıt yok." : b.toString(), all.isEmpty() ? Look.GREEN : Look.AMBER)));
    }

    // ------------------------------------------------------------------ iletiler

    static String icon(Status s) {
        return s == Status.ACIK ? "\u23F3" : s == Status.KABUL ? "\u2705" : s == Status.KISALTILDI ? "\u23F1\uFE0F" : s == Status.RET ? "\u274C" : "\u25AB\uFE0F";
    }

    static String label(Status s) {
        return s == Status.ACIK ? "inceleniyor" : s == Status.KABUL ? "kabul edildi, ban kalktı" : s == Status.KISALTILDI ? "ban kısaltıldı" : s == Status.RET ? "reddedildi" : "ban başka yoldan bitti";
    }

    static JsonObject embed(Settings s, Appeal x) {
        StringBuilder b = new StringBuilder(Look.lines(x.text));
        if (!x.talk.isEmpty()) {
            b.append("\n");
            for (String l : x.talk.split("\n")) {
                String[] p = l.split("\t", 3);
                if (p.length == 3) {
                    b.append(p[0].equals("Y") ? "\n\uD83D\uDEE1\uFE0F **" : "\n\uD83D\uDC64 **").append(Look.plain(p[1])).append(":** ").append(Look.plain(p[2]));
                }
            }
        }
        JsonObject e = Look.card("itiraz", "\u2696\uFE0F Ban itirazı #" + x.id + ": " + Look.plain(x.name), Look.cut(b.toString(), 3500), x.open() ? Look.AMBER : x.status == Status.KABUL || x.status == Status.KISALTILDI ? Look.GREEN : Look.GRAY);
        Look.head(e, s, x.name, x.uuid.length() == 36 ? x.uuid : "");
        Look.field(e, "Discord", "<@" + x.user + "> (" + Look.plain(x.account) + ")");
        Look.field(e, "Durum", icon(x.status) + " " + label(x.status) + (x.by.isEmpty() ? "" : " (" + Look.plain(x.by) + ")"));
        if (!x.proof.isEmpty()) {
            // Baglantidaki alt cizgi gibi harfler bozulmasin
            Look.wide(e, "Kanıt", x.proof.matches("https?://\\S+") ? "<" + x.proof.replace(">", "") + ">" : Look.plain(x.proof));
        }
        Look.wide(e, "Yasağın sebebi", Look.plain(x.reason));
        Look.field(e, "Yasaklayan", Look.plain(x.banner));
        Look.field(e, "Yasaklandığı an", "<t:" + x.banned / 1000 + ":f>");
        Look.field(e, "Bitiş", x.until == 0 ? "süresiz" : "<t:" + x.until / 1000 + ":R>");
        if (!x.answer.isEmpty()) {
            Look.wide(e, "Oyuncuya cevap", Look.plain(x.answer));
        }
        Look.footer(e, "Yasak no: #" + x.ban);
        Look.time(e, x.time);
        return e;
    }

    private JsonObject message(Appeal x) {
        JsonObject look = Look.row(Look.button(Look.GRAY_BUTTON, "Dosya", "\uD83D\uDDC2\uFE0F", "dosya|" + x.name), Look.button(Look.GRAY_BUTTON, "İhlaller", "\uD83D\uDCDC", "gecmis|" + x.name),
                Look.button(Look.GRAY_BUTTON, "Yasak geçmişi", "\uD83D\uDD28", "yasak|" + x.name + "|bilgi"));
        JsonObject e = embed(plugin.settings(), x);
        String id = "itiraz|" + x.id + "|";
        return !x.open() ? Look.message(e, look) : Look.message(e, Look.row(Look.button(Look.GREEN_BUTTON, "Kabul et", "\u2705", id + "kabul"), Look.button(Look.BLUE_BUTTON, "Süreyi kısalt", "\u23F1\uFE0F", id + "kisalt"),
                Look.button(Look.RED_BUTTON, "Reddet", "\u274C", id + "ret"), Look.button(Look.GRAY_BUTTON, "Soru sor", "\uD83D\uDCAC", id + "sor")), look);
    }

    /** Yetkili kanalindaki karti gonderir ya da yerinde yeniler. */
    private void card(Appeal x, boolean fresh) {
        JsonObject m = message(x);
        if (!fresh && !x.message.isEmpty() && bot.edit(x.message, m)) {
            return;
        }
        if (!fresh && !x.open()) {
            return;
        }
        Settings s = plugin.settings();
        if (!s.appealPing.isEmpty()) {
            m.addProperty("content", s.appealPing);
            m.add("allowed_mentions", Json.object("parse", Json.array("everyone", "roles")));
        }
        String id = bot.post(s.appealChannel, m, null);
        if (!id.isEmpty()) {
            x.message = s.appealChannel + "/" + id;
            appeals().placed(x.id, x.message);
        }
    }

    /** Kart yerinde yenilenince kimse haber almaz: altina kisa bir cevap yazilir. */
    private void ping(Appeal x, String text) {
        String[] at = x.message.split("/");
        if (at.length != 2) {
            return;
        }
        JsonObject m = Json.object("content", text, "allowed_mentions", Json.object("parse", new JsonArray()), "message_reference", Json.object("message_id", at[1], "fail_if_not_exists", false));
        bot.post(at[0], m, null);
    }

    /** Sonucu oyuncuya yazar. @return ulasti mi */
    private boolean tell(Appeal x) {
        String text = x.status == Status.KABUL ? "Banın kaldırıldı, oyuna girebilirsin." : x.status == Status.KISALTILDI ? "Banın kısaltıldı, bitiş: <t:" + x.until / 1000 + ":f>"
                : x.status == Status.RET ? "İtirazın reddedildi." + (plugin.settings().appealAgain > 0 ? " <t:" + (x.closed + plugin.settings().appealAgain) / 1000 + ":R> yeniden itiraz edebilirsin." : "")
                : "Banın sona erdi, oyuna girebilirsin.";
        JsonObject e = Look.card("itiraz-sonuc", icon(x.status) + " Ban itirazın sonuçlandı (#" + x.id + ")", text, x.status == Status.RET ? Look.GRAY : Look.GREEN);
        Look.field(e, "Oyuncu", Look.plain(x.name));
        if (!x.answer.isEmpty() && x.status != Status.KAPANDI) {
            Look.wide(e, "Yetkilinin notu", Look.plain(x.answer));
        }
        return bot.whisper(x.user, Look.message(e));
    }

    /** Yasak itiraz disinda bitti; yasak is parcaciginda cagrilir. */
    void ended(Ban b, String how, boolean replaced) {
        appeals().ended(b.number(), how, all -> {
            for (Appeal x : all) {
                bot.run(() -> {
                    card(x, false);
                    if (!replaced) {
                        tell(x);
                    }
                });
            }
        });
    }
}
