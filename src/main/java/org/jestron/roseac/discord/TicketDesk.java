package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.TicketRules;
import org.jestron.roseac.config.TicketRules.Topic;
import org.jestron.roseac.control.Code;
import org.jestron.roseac.violation.Staff;
import org.jestron.roseac.violation.Tickets;
import org.jestron.roseac.violation.Tickets.Status;
import org.jestron.roseac.violation.Tickets.Ticket;

import java.io.File;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** Destek talepleri: listeli ileti, form, kisiye ozel kanal, dokum. Yetki her tiklamada yeniden denetlenir. */
final class TicketDesk {

    static final long MANAGE_CHANNELS = 1L << 4;
    private static final long REACT = 1L << 6;
    static final long VIEW = 1L << 10;
    private static final long SEND = 1L << 11;
    private static final long EMBED = 1L << 14;
    private static final long ATTACH = 1L << 15;
    private static final long HISTORY = 1L << 16;
    static final long MANAGE_ROLES = 1L << 28;
    /** Talebi gorenlerin izinleri. */
    private static final long TALK = VIEW | SEND | EMBED | ATTACH | HISTORY | REACT;
    /** Botlarin yukleyebildigi en buyuk dosya. */
    private static final int FILE = 10 * 1024 * 1024 - 65_536;
    /** Dokumde en cok sayfa (100 ileti) ve aktarilan en cok dosya. */
    private static final int PAGES = 50;
    private static final int KEPT = 50;
    private static final long SWEEP = 600_000L;
    private static final String PANEL = "destek.panel";
    private static final String PARENT = "destek.kategori";

    enum Why { TAMAM, KAPALI, COK, BEKLE, MESGUL, VERITABANI, IZIN, DOLU, HATA }

    static final class Outcome {
        final Why why;
        final Ticket ticket;
        final long seconds;

        Outcome(Why why, Ticket ticket, long seconds) {
            this.why = why;
            this.ticket = ticket;
            this.seconds = seconds;
        }
    }

    private final Bot bot;
    private final RoseAC plugin;
    private final Desk desk;
    private final Map<Long, Ticket> open = new ConcurrentHashMap<>();
    private final Map<String, Ticket> channels = new ConcurrentHashMap<>();
    /** Talebi su an acilanlar: cift tiklama iki kanal acmasin. */
    private final Set<String> opening = ConcurrentHashMap.newKeySet();
    private final Set<Long> finishing = ConcurrentHashMap.newKeySet();
    private final Set<Long> told = ConcurrentHashMap.newKeySet();
    private final Set<Long> warned = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> last = new ConcurrentHashMap<>();
    private final AtomicBoolean resetting = new AtomicBoolean();
    private final AtomicBoolean loading = new AtomicBoolean();
    private volatile boolean loaded;
    private volatile long nextSweep;
    private long nextLoad;

    TicketDesk(Bot bot, Desk desk) {
        this.bot = bot;
        this.plugin = bot.plugin;
        this.desk = desk;
    }

    private TicketRules rules() {
        return plugin.ticketRules();
    }

    private Tickets store() {
        return plugin.bans().tickets;
    }

    private static <T> T wait(Consumer<Consumer<T>> work) throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<T> f = new CompletableFuture<>();
        work.accept(f::complete);
        return f.get(12, TimeUnit.SECONDS);
    }

    // ------------------------------------------------------------------ durum

    /** Talep alinabiliyor mu. */
    boolean working() {
        return bot.state == Bot.State.READY && loaded && rules().ready();
    }

    /** Acik talepler, eskiden yeniye. */
    List<Ticket> all() {
        List<Ticket> out = new ArrayList<>();
        for (Ticket t : open.values()) {
            if (t.status == Status.ACIK) {
                out.add(t);
            }
        }
        out.sort((a, b) -> Long.compare(a.id, b.id));
        return out;
    }

    Ticket at(String channel) {
        return channels.get(channel);
    }

    /** Ayarda sorun varsa ne yapilmali. */
    List<String> problems() {
        List<String> out = new ArrayList<>();
        TicketRules r = rules();
        if (!r.ready()) {
            return out;
        }
        if (!bot.can(MANAGE_CHANNELS)) {
            out.add("Destek talebi: botun Kanalları Yönet izni yok, kanal açamaz. Botu yeniden ekle: " + bot.invite());
        } else if (!bot.can(MANAGE_ROLES)) {
            out.add("Destek talebi: botun Rolleri Yönet izni yok, talebe sonradan kişi ve rol eklenemez");
        }
        if (r.viewers(null, plugin.settings().botAdmins).isEmpty()) {
            out.add("Destek talebi: talepleri görecek rol yok, yalnızca Discord yöneticileri görür. `/destek rol` ile ekle");
        }
        Set<String> all = new LinkedHashSet<>(r.roles);
        r.topics.values().forEach(t -> all.addAll(t.roles));
        for (String id : all) {
            if (!bot.knowsRole(id)) {
                out.add("Destek talebi: " + id + " numaralı rol bu sunucuda yok (destek.yml)");
            }
        }
        return out;
    }

    /** Bot baglandi ya da ayarlar yenilendi. */
    void ready() throws IOException {
        TicketRules r = rules();
        if (!r.ready()) {
            return;
        }
        panel(r);
        if (loaded) {
            desk.work(this::sweep);
        } else {
            load();
        }
    }

    void tick(long now) {
        if (!rules().ready()) {
            return;
        }
        if (!loaded && now > nextLoad) {
            load();
        } else if (loaded && now > nextSweep) {
            nextSweep = now + SWEEP;
            desk.work(this::sweep);
        }
    }

    private void load() {
        nextLoad = System.currentTimeMillis() + 30_000L;
        if (!loading.compareAndSet(false, true)) {
            return;
        }
        store().open(bot.guild, list -> {
            loading.set(false);
            if (list == null || loaded) {
                return;
            }
            for (Ticket t : list) {
                if (t.channel.isEmpty()) {
                    // Kanali acilamadan sunucu kapanmis
                    store().drop(t.id);
                } else {
                    open.put(t.id, t);
                    channels.put(t.channel, t);
                }
            }
            loaded = true;
            nextSweep = System.currentTimeMillis() + SWEEP;
            desk.work(this::sweep);
        });
    }

    /** Yarim kalan kapanislari bitirir; kanali elle silinmis ve uzun suredir yazilmayan talepleri kapatir. */
    private void sweep() throws IOException, InterruptedException, ExecutionException, TimeoutException {
        for (Ticket t : new ArrayList<>(open.values())) {
            if (bot.state != Bot.State.READY) {
                return;
            }
            if (t.status != Status.ACIK) {
                finish(t);
            } else if (alive(t)) {
                Http.Reply r = bot.rest.call("GET", "/channels/" + t.channel, null);
                long said = said(Json.text(r.json(), "last_message_id")), idle = rules().idle;
                if (idle > 0 && r.ok() && Math.max(said, t.time) + idle < System.currentTimeMillis()) {
                    close(t, "RoseAC", "Uzun süre yazılmadığı için kapandı");
                }
            }
        }
    }

    /** Discord numarasinin icindeki zaman. */
    static long said(String id) {
        return id.matches("\\d{10,20}") ? (Long.parseUnsignedLong(id) >>> 22) + 1_420_070_400_000L : 0;
    }

    /** Kanal duruyor mu; elle silindiyse talep kapanir. */
    private boolean alive(Ticket t) throws IOException {
        if (bot.rest.call("GET", "/channels/" + t.channel, null).code != 404) {
            return true;
        }
        lost(t);
        return false;
    }

    private void lost(Ticket t) {
        synchronized (t) {
            if (t.status == Status.ACIK) {
                t.status = Status.KAPANIYOR;
                t.closed = System.currentTimeMillis();
                store().close(t.id, "", "Kanal Discord'dan silindi", t.closed, x -> { });
            }
        }
        done(t);
    }

    private void done(Ticket t) {
        t.status = Status.KAPALI;
        store().finished(t.id);
        open.remove(t.id);
        channels.remove(t.channel);
        told.remove(t.id);
        warned.remove(t.id);
    }

    // ------------------------------------------------------------------ listeli ileti

    /** Emoji ya da sunucunun kendi emojisi; anlasilmazsa null. */
    static JsonObject emoji(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<(a?):(\\w{2,32}):(\\d{15,21})>").matcher(s);
        if (m.matches()) {
            return Json.object("name", m.group(2), "id", m.group(3), "animated", !m.group(1).isEmpty());
        }
        // Yazi yollanirsa Discord butun iletiyi reddeder
        return s.isEmpty() || s.length() > 16 || s.codePoints().anyMatch(c -> Character.isLetterOrDigit(c) && c > 127 || c < 128 && !(Character.isDigit(c) || c == '#' || c == '*'))
                || s.codePoints().allMatch(c -> c < 128) ? null : Json.object("name", s);
    }

    private JsonObject menu(TicketRules r) {
        JsonArray options = new JsonArray();
        for (Topic t : r.topics.values()) {
            JsonObject o = Json.object("label", t.name.isEmpty() ? t.id : t.name, "value", t.id);
            if (!t.about.isEmpty()) {
                o.addProperty("description", t.about);
            }
            JsonObject e = emoji(t.emoji);
            if (e != null) {
                o.add("emoji", e);
            }
            options.add(o);
        }
        return Look.row(Json.object("type", 3, "custom_id", Look.ID + "destek|-|konu", "placeholder", r.placeholder, "options", options));
    }

    private JsonObject list(TicketRules r) {
        return Look.message(Look.card("destek-liste", r.title, r.text, r.color), menu(r));
    }

    private void panel(TicketRules r) throws IOException {
        if (!bot.usable(r.panel)) {
            return;
        }
        String[] at = plugin.state().text(PANEL).split("/");
        if (at.length == 2 && at[0].equals(r.panel)) {
            if (bot.rest.call("PATCH", "/channels/" + at[0] + "/messages/" + at[1], list(r)).code != 404) {
                return;
            }
        } else if (at.length == 2) {
            bot.rest.call("DELETE", "/channels/" + at[0] + "/messages/" + at[1], null);
        }
        String id = bot.post(r.panel, list(r), null);
        plugin.state().set(PANEL, id.isEmpty() ? null : r.panel + "/" + id);
    }

    /** Secim listede takili kalirsa ayni konu ikinci kez secilemez: ileti yenilenince bosalir. */
    private void reset(JsonObject i) {
        String id = Json.text(Json.child(i, "message"), "id");
        if (!id.isEmpty() && plugin.state().text(PANEL).endsWith("/" + id) && resetting.compareAndSet(false, true)) {
            desk.later(() -> {
                resetting.set(false);
                TicketRules r = rules();
                if (r.ready() && bot.usable(r.panel)) {
                    bot.edit(plugin.state().text(PANEL), list(r));
                }
            }, 2500);
        }
    }

    // ------------------------------------------------------------------ komutlar

    static JsonArray commands() {
        JsonObject topic = Desk.option(3, "konu", "Yalnızca bu konu için (boş = hepsi)", false, true);
        JsonObject parent = Desk.option(7, "kategori", "Talep kanallarının açılacağı kategori", false, false), log = Desk.option(7, "kayit", "Dökümlerin gideceği yetkili kanalı", false, false);
        parent.add("channel_types", Json.array(4));
        log.add("channel_types", Json.array(0));
        return Json.array(
                Desk.sub("ac", "Destek talebi aç"),
                Desk.sub("kapat", "Bu kanaldaki talebi kapat", Desk.option(3, "sebep", "Sonuç; açan kişi görür", false, false)),
                Desk.sub("liste", "Açık talepler (yetkili)"),
                Desk.sub("ekle", "Bu talebe birini ekle (yetkili)", Desk.option(6, "kisi", "Eklenecek kişi", true, false)),
                Desk.sub("cikar", "Bu talepten birini çıkar (yetkili)", Desk.option(6, "kisi", "Çıkarılacak kişi", true, false)),
                Desk.sub("puan", "Yetkililerin kapattığı talepler ve puanları (yetkili)"),
                Desk.sub("panel", "Talep listesini bu kanala koy (yönetici)", Desk.option(3, "baslik", "Üstteki başlık", false, false), Desk.option(3, "metin", "Altındaki yazı", false, false)),
                Desk.sub("rol", "Talepleri görecek rolü ekle ya da çıkar (yönetici)", Desk.option(8, "rol", "Rol; listede varsa çıkarılır", true, false), topic),
                Desk.sub("kanal", "Kategori ve kayıt kanalını ayarla (yönetici)", parent, log));
    }

    private boolean manager(Desk.Who who) {
        return who.top || who.roles.stream().anyMatch(plugin.settings().botAdmins::contains);
    }

    private Set<String> viewers(Topic t) {
        return rules().viewers(t, plugin.settings().botAdmins);
    }

    private boolean staff(Desk.Who who, String topic) {
        return who.top || who.roles.stream().anyMatch(viewers(rules().topics.get(topic))::contains);
    }

    /** Herhangi bir konuya bakabiliyor. */
    private boolean staff(Desk.Who who) {
        return manager(who) || rules().topics.keySet().stream().anyMatch(t -> staff(who, t));
    }

    /** Once pencere acan dugmeler. */
    static boolean asks(String what) {
        return what.equals("konu") || what.equals("kapat");
    }

    void handle(Answer a, JsonObject i, Desk.Who who, int type, String id, String what, JsonObject options)
            throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (what.startsWith("puan") && type == 3) {
            rate(a, who, AppealDesk.number(id), what);
            return;
        }
        if (!rules().active) {
            a.text("Destek talepleri kapalı", "Açmak için destek.yml içinde `aktif: true` yap.", Look.GRAY);
            return;
        }
        switch (what) {
            case "panel":
            case "rol":
            case "kanal":
                if (!manager(who)) {
                    a.text("Yetkin yok", "Bunu yalnızca Discord yöneticileri ve `yetkili-roller` yapabilir.", Look.GRAY);
                } else if (what.equals("panel")) {
                    place(a, i, options);
                } else if (what.equals("rol")) {
                    role(a, options);
                } else {
                    rooms(a, options);
                }
                return;
            case "liste":
            case "puan":
                if (!staff(who)) {
                    refuse(a);
                } else if (what.equals("liste")) {
                    show(a, who);
                } else {
                    scores(a);
                }
                return;
            case "ac":
                if (refused(a, who)) {
                    return;
                }
                a.message(list(rules()));
                return;
            case "konu":
                reset(i);
                if (!refused(a, who)) {
                    Topic t = rules().topics.get(Json.text(options, "secim"));
                    if (t == null) {
                        a.text("Bu konu artık yok", "Listeyi yenilemek için birazdan yeniden dene.", Look.GRAY);
                    } else {
                        a.modal(form(t, who));
                    }
                }
                return;
            case "gonder":
                submit(a, who, id, options);
                return;
            default:
        }
        Ticket t = type == 2 ? channels.get(Json.text(i, "channel_id")) : open.get(AppealDesk.number(id));
        if (t == null || t.status != Status.ACIK) {
            a.text(type == 2 ? "Burası bir talep kanalı değil" : "Bu talep kapanmış", type == 2 ? "Komutu açık bir talebin kanalında yaz." : "", Look.GRAY);
            return;
        }
        boolean staff = staff(who, t.topic), owner = !t.user.isEmpty() && t.user.equals(who.id);
        if (what.equals("kapat") ? !staff && !(owner && rules().ownerCloses) : !staff) {
            refuse(a);
            return;
        }
        switch (what) {
            case "kapat":
                if (type == 3) {
                    a.modal(Json.object("custom_id", Look.ID + "destek|" + t.id + "|kapat", "title", "Talebi kapat: #" + t.id, "components", Json.array(
                            label("Sonuç", staff ? "İsteğe bağlı, açan kişi görür" : "İsteğe bağlı", Json.object("type", 4, "custom_id", "sebep", "style", 2, "required", false, "max_length", 400)))));
                    return;
                }
                if (close(t, who.name, Json.text(options, "sebep").trim())) {
                    a.text("\uD83D\uDD12 Talep kapatıldı", "Kanal birazdan silinecek.", Look.GREEN);
                } else {
                    a.text("Talep kapatılamadı", "Başkası kapatmış ya da veritabanına ulaşılamıyor olabilir.", Look.GRAY);
                }
                return;
            case "ustlen":
                claim(a, t, who);
                return;
            case "ekle":
            case "cikar":
                member(a, t, who, Json.text(options, "kisi"), Json.child(Json.child(Json.child(i, "data"), "resolved"), "users"), what.equals("ekle"));
                return;
            default:
                a.text("Bilinmeyen işlem", "", Look.GRAY);
        }
    }

    private static void refuse(Answer a) throws IOException {
        a.text("Yetkin yok", "Bunu yalnızca talepleri gören roller yapabilir.", Look.GRAY);
    }

    // ------------------------------------------------------------------ talep acma

    private static JsonObject label(String name, String about, JsonObject input) {
        JsonObject o = Json.object("type", 18, "label", Look.cut(name, 45), "component", input);
        if (!about.isEmpty()) {
            o.addProperty("description", Look.cut(about, 100));
        }
        return o;
    }

    private JsonObject form(Topic t, Desk.Who who) {
        TicketRules r = rules();
        Links.Link l = bot.links == null ? null : bot.links.of(who.id);
        JsonObject name = Json.object("type", 4, "custom_id", "ad", "style", 1, "required", true, "min_length", 2, "max_length", 32, "placeholder", "Oyundaki adın");
        if (l != null && l.name.length() >= 2 && l.name.length() <= 32) {
            name.addProperty("value", l.name);
        }
        JsonArray all = Json.array(label("Oyuncu Adı", "", name));
        if (t.target) {
            all.add(label("Şikayet ettiğin oyuncu", "", Json.object("type", 4, "custom_id", "hedef", "style", 1, "required", true, "min_length", 2, "max_length", 32, "placeholder", "Oyundaki adı")));
        }
        JsonObject text = Json.object("type", 4, "custom_id", "metin", "style", 2, "required", true, "min_length", 5, "max_length", 2000);
        if (!t.hint.isEmpty()) {
            text.addProperty("placeholder", t.hint);
        }
        all.add(label("Açıklama", "", text));
        if (r.files > 0) {
            all.add(label("Ek", "İsteğe bağlı: resim, video, kayıt (en fazla " + r.files + ")", Json.object("type", 19, "custom_id", "ek", "required", false, "min_values", 0, "max_values", r.files)));
        }
        String title = (emoji(t.emoji) == null || t.emoji.startsWith("<") ? "" : t.emoji + " ") + (t.name.isEmpty() ? t.id : t.name);
        return Json.object("custom_id", Look.ID + "destek|" + t.id + "|gonder", "title", Look.cut(title, 45), "components", all);
    }

    /** Talep acamayacaksa nedenini yazar. */
    private boolean refused(Answer a, Desk.Who who) throws IOException {
        Outcome o = check(who.id, "");
        if (o == null) {
            return false;
        }
        explain(a, o, "");
        return true;
    }

    private void explain(Answer a, Outcome o, String text) throws IOException {
        // Yazdigi kaybolmasin
        String copy = text.isEmpty() ? "" : "\n\nYazdığın metin:\n```\n" + Look.cut(text.replace("`", "'"), 2500) + "\n```";
        switch (o.why) {
            case KAPALI:
                a.text("Şu an talep alınamıyor", (rules().panel.isEmpty() ? "Destek sistemi henüz kurulmamış (`/destek panel`)." : "Bot hazırlanıyor, birazdan yeniden dene.") + copy, Look.GRAY);
                return;
            case COK: {
                StringBuilder b = new StringBuilder();
                for (Ticket t : all()) {
                    if (t.user.equals(o.ticket.user)) {
                        b.append(" <#").append(t.channel).append(">");
                    }
                }
                a.text("Zaten açık talebin var", "Önce onu tamamla:" + b + copy, Look.AMBER);
                return;
            }
            case BEKLE:
                a.text("Biraz bekle", o.seconds + " saniye sonra yeni talep açabilirsin." + copy, Look.GRAY);
                return;
            case MESGUL:
                a.text("Talebin zaten açılıyor", "", Look.GRAY);
                return;
            case IZIN:
                a.text("Talep kanalı açılamadı", "Botun izni eksik. Bir yöneticiye haber ver: `/yonet bot` nedenini yazar." + copy, Look.RED);
                return;
            case DOLU:
                a.text("Talep kanalı açılamadı", "Bu Discord sunucusunda kanal sınırı dolmuş. Bir yöneticiye haber ver." + copy, Look.RED);
                return;
            default:
                a.text("Talep kaydedilemedi", "Birazdan yeniden dene." + copy, Look.GRAY);
        }
    }

    private boolean same(Ticket t, String user, String uuid) {
        return !user.isEmpty() && t.user.equals(user) || !uuid.isEmpty() && t.uuid.equals(uuid);
    }

    /** @return acabilirse null */
    private Outcome check(String user, String uuid) {
        TicketRules r = rules();
        if (!working()) {
            return new Outcome(Why.KAPALI, null, 0);
        }
        int n = 0;
        Ticket one = null;
        for (Ticket t : all()) {
            if (same(t, user, uuid)) {
                n++;
                one = t;
            }
        }
        if (n >= r.limit) {
            // Kanali elle silinmis talep hakkini yemesin
            Ticket t = one;
            desk.work(() -> alive(t));
            return new Outcome(Why.COK, one, 0);
        }
        long now = System.currentTimeMillis();
        last.values().removeIf(x -> x + 86_400_000L < now);
        long left = Math.max(last.getOrDefault(user, 0L), last.getOrDefault(uuid, 0L)) + r.wait - now;
        return left > 0 ? new Outcome(Why.BEKLE, null, (left + 999) / 1000) : null;
    }

    private void submit(Answer a, Desk.Who who, String id, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Topic topic = rules().topics.get(id);
        String text = Json.text(options, "metin").trim();
        if (topic == null) {
            a.text("Bu konu artık yok", "Listeden yeniden seç.", Look.GRAY);
            return;
        }
        Ticket t = new Ticket();
        t.time = System.currentTimeMillis();
        t.topic = topic.id;
        t.name = name(Json.text(options, "ad"));
        t.target = name(Json.text(options, "hedef"));
        t.user = who.id;
        t.account = who.tag;
        t.text = text;
        Links.Link l = bot.links == null ? null : bot.links.of(who.id);
        if (l != null && l.name.equalsIgnoreCase(t.name)) {
            t.uuid = l.player.toString();
            t.name = l.name;
        }
        JsonArray files = Json.list(options, "dosyalar");
        Outcome o = create(t, topic, files.size());
        if (o.why != Why.TAMAM) {
            explain(a, o, text);
            return;
        }
        a.text("\u2705 Talebin açıldı: #" + t.id, "Yetkililer burada cevap verecek: <#" + t.channel + ">", Look.GREEN);
        for (JsonElement f : files) {
            attach(t.channel, f.getAsJsonObject(), "");
        }
    }

    private static String name(String s) {
        return Look.cut(s.replaceAll("[\\p{Cntrl}\u00a7]+", "").trim(), 32);
    }

    /** Oyundan acilan talep. Sonuc bot is parcaciginda gelir. */
    void fromGame(Ticket t, Topic topic, Consumer<Outcome> result) {
        Links.Link l = bot.links == null ? null : bot.links.of(java.util.UUID.fromString(t.uuid));
        if (l != null) {
            t.user = l.discord;
            t.account = l.account;
        }
        desk.work(() -> {
            Outcome o = new Outcome(Why.HATA, null, 0);
            try {
                o = create(t, topic, 0);
            } finally {
                result.accept(o);
            }
        });
    }

    private Outcome create(Ticket t, Topic topic, int files) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String key = t.user.isEmpty() ? t.uuid : t.user;
        if (!opening.add(key)) {
            return new Outcome(Why.MESGUL, null, 0);
        }
        try {
            Outcome no = check(t.user, t.uuid);
            if (no != null) {
                return no;
            }
            t.text = Code.mask(t.text);
            t.guild = bot.guild;
            Integer before = TicketDesk.<Integer>wait(r -> store().add(t, r));
            if (before == null) {
                return new Outcome(Why.VERITABANI, null, 0);
            }
            t.before = before;
            Outcome made = null;
            try {
                made = channel(t, topic);
            } finally {
                if (made == null || made.why != Why.TAMAM) {
                    store().drop(t.id);
                }
            }
            if (made.why != Why.TAMAM) {
                return made;
            }
            open.put(t.id, t);
            channels.put(t.channel, t);
            store().placed(t.id, t.channel, t.card);
            last.put(key, System.currentTimeMillis());
            plugin.support().opened(t, topic, files);
            return made;
        } finally {
            opening.remove(key);
        }
    }

    private long mask(long wanted) {
        return bot.can(8) ? wanted : wanted & bot.rights;
    }

    private JsonObject allow(String id, boolean member, long bits) {
        return Json.object("id", id, "type", member ? 1 : 0, "allow", String.valueOf(mask(bits)), "deny", "0");
    }

    private JsonArray doors(Ticket t, Topic topic) {
        JsonArray out = Json.array(Json.object("id", bot.guild, "type", 0, "allow", "0", "deny", String.valueOf(VIEW)), allow(bot.self, true, TALK | MANAGE_CHANNELS));
        for (String r : t == null ? Collections.<String>emptySet() : viewers(topic)) {
            // Silinmis rol butun kanali reddettirir
            if (bot.knowsRole(r)) {
                out.add(allow(r, false, TALK));
            }
        }
        if (t != null && !t.user.isEmpty()) {
            out.add(allow(t.user, true, TALK));
        }
        return out;
    }

    /** Taleplerin duracagi kategori; yazilmamissa bot bir kez acar. */
    private synchronized String parent(boolean fresh) throws IOException {
        String wanted = rules().parent, id = plugin.state().text(PARENT);
        if (!wanted.isEmpty()) {
            return fresh ? "" : wanted;
        }
        if (!id.isEmpty() && !fresh) {
            return id;
        }
        Http.Reply r = bot.rest.call("POST", "/guilds/" + bot.guild + "/channels", Json.object("name", "Destek Talepleri", "type", 4, "permission_overwrites", doors(null, null)));
        id = r.ok() ? Json.text(r.json(), "id") : "";
        plugin.state().set(PARENT, id.isEmpty() ? null : id);
        return id;
    }

    private static String slug(Ticket t) {
        String who = t.name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "");
        return t.topic + "-" + t.id + (who.isEmpty() ? "" : "-" + who);
    }

    private Outcome channel(Ticket t, Topic topic) throws IOException {
        JsonObject body = Json.object("name", slug(t), "type", 0, "topic", Look.cut("#" + t.id + " " + topic.name + " | " + t.name + (t.account.isEmpty() ? " (oyundan)" : " | " + t.account), 1000),
                "permission_overwrites", doors(t, topic));
        String parent = parent(false);
        Http.Reply r = null;
        for (int i = 0; i < 2; i++) {
            if (parent.isEmpty()) {
                body.remove("parent_id");
            } else {
                body.addProperty("parent_id", parent);
            }
            r = bot.rest.call("POST", "/guilds/" + bot.guild + "/channels", body);
            if (r.ok() || parent.isEmpty() || r.code != 400 && r.code != 404 || full(r)) {
                break;
            }
            // Kategori silinmis ya da 50 kanali dolmus
            parent = parent(true);
        }
        if (!r.ok()) {
            bot.problem = "Destek talebi kanalı açılamadı: " + (r.code == 403 ? "botun Kanalları Yönet izni yok. Botu yeniden ekle: " + bot.invite() : r.error());
            plugin.getLogger().warning("Discord botu: " + bot.problem);
            return new Outcome(r.code == 403 ? Why.IZIN : full(r) ? Why.DOLU : Why.HATA, null, 0);
        }
        t.channel = Json.text(r.json(), "id");
        Set<String> ping = rules().ping ? viewers(topic) : Collections.<String>emptySet();
        JsonObject m = card(t);
        StringBuilder b = new StringBuilder(t.user.isEmpty() ? "" : "<@" + t.user + ">");
        JsonArray roles = new JsonArray();
        for (String x : ping) {
            if (bot.knowsRole(x)) {
                b.append(" <@&").append(x).append(">");
                roles.add(x);
            }
        }
        m.addProperty("content", b.toString().trim());
        m.add("allowed_mentions", Json.object("users", t.user.isEmpty() ? new JsonArray() : Json.array(t.user), "roles", roles));
        r = bot.rest.call("POST", "/channels/" + t.channel + "/messages", m);
        if (!r.ok()) {
            bot.problem = "Destek talebi kartı gönderilemedi: " + r.error();
            plugin.getLogger().warning("Discord botu: " + bot.problem);
            bot.rest.call("DELETE", "/channels/" + t.channel, null);
            return new Outcome(r.code == 403 ? Why.IZIN : Why.HATA, null, 0);
        }
        t.card = Json.text(r.json(), "id");
        return new Outcome(Why.TAMAM, t, 0);
    }

    /** Sunucuda en cok 500 kanal olabilir. */
    private static boolean full(Http.Reply r) {
        return Json.number(r.json(), "code", 0) == 30013;
    }

    // ------------------------------------------------------------------ kart

    private String title(Ticket t) {
        Topic x = rules().topics.get(t.topic);
        return (x == null || emoji(x.emoji) == null ? "" : x.emoji + " ") + (x == null || x.name.isEmpty() ? t.topic : x.name) + " \u2022 #" + t.id;
    }

    /** Kanaldaki ilk ileti. Acan kisi de gorur: ceza bilgisi buraya yazilmaz. */
    private JsonObject card(Ticket t) {
        JsonObject e = Look.card("destek-talep", title(t), Look.lines(t.text), rules().color);
        if (Staff.valid(t.name)) {
            Look.head(e, plugin.settings(), t.name, t.uuid);
        }
        Look.field(e, "Oyuncu", Look.code(t.name) + (t.verified() ? "\n\u2705 doğrulandı" : "\n\u26A0\uFE0F doğrulanmadı"));
        Look.field(e, "Discord", t.user.isEmpty() ? "Oyundan açtı" : "<@" + t.user + ">");
        if (!t.target.isEmpty()) {
            Look.field(e, "Şikayet edilen", Look.code(t.target));
        }
        Look.field(e, "İlgilenen", t.ownerId.isEmpty() ? t.owner.isEmpty() ? "Bekliyor" : Look.plain(t.owner) : "<@" + t.ownerId + ">");
        if (t.before > 0) {
            Look.field(e, "Önceki talepleri", String.valueOf(t.before));
        }
        if (!t.verified()) {
            Look.wide(e, "Adını doğrula", "Oyuna gir, sohbette çıkan **Benim** yazısına tıkla.");
        }
        Look.footer(e, t.user.isEmpty() ? "Buraya yazdığın oyuncuya oyunda gider. // ile başlayan gitmez" : "Resmin ya da kaydın varsa bu kanala atabilirsin");
        Look.time(e, t.time);
        List<Object> row = new ArrayList<>(Arrays.asList(Look.button(t.owner.isEmpty() ? Look.GREEN_BUTTON : Look.GRAY_BUTTON, t.owner.isEmpty() ? "Üstlen" : "Bırak / devral", "\u270B", "destek|" + t.id + "|ustlen"),
                Look.button(Look.RED_BUTTON, "Kapat", "\uD83D\uDD12", "destek|" + t.id + "|kapat")));
        if (Staff.valid(t.name)) {
            row.add(Look.button(Look.GRAY_BUTTON, "Oyuncu dosyası", "\uD83D\uDDC2\uFE0F", "dosya|" + t.name));
        }
        if (Staff.valid(t.target) && !t.target.equalsIgnoreCase(t.name)) {
            row.add(Look.button(Look.GRAY_BUTTON, "Şikayet edilenin dosyası", "\uD83D\uDD0E", "dosya|" + t.target));
        }
        return Look.message(e, Look.row(row.toArray()));
    }

    private void refresh(Ticket t) {
        bot.edit(t.channel + "/" + t.card, card(t));
    }

    /** Kanala kisa bilgi. */
    private void note(Ticket t, String text) throws IOException {
        bot.rest.call("POST", "/channels/" + t.channel + "/messages", Look.message(Look.card("destek-bilgi", null, text, Look.GRAY)));
    }

    private void claim(Answer a, Ticket t, Desk.Who who) throws IOException {
        boolean mine;
        synchronized (t) {
            mine = t.ownerId.equals(who.id);
            t.owner = mine ? "" : who.name;
            t.ownerId = mine ? "" : who.id;
        }
        store().own(t.id, t.owner, t.ownerId);
        a.text(mine ? "Talebi bıraktın" : "\u270B Talep sende", "", mine ? Look.GRAY : Look.GREEN);
        refresh(t);
        note(t, mine ? "<@" + who.id + "> talebi bıraktı." : "\u270B <@" + who.id + "> bu taleple ilgileniyor.");
        if (!mine) {
            plugin.support().news(t, "ilgilenen", "yetkili", who.name);
        }
    }

    /** Oyundaki yetkili ustlendi ya da birakti. */
    void claim(Ticket t, String name) {
        boolean mine;
        synchronized (t) {
            mine = t.ownerId.isEmpty() && t.owner.equals(name);
            t.owner = mine ? "" : name;
            t.ownerId = "";
        }
        store().own(t.id, t.owner, "");
        desk.work(() -> {
            refresh(t);
            note(t, mine ? "**" + Look.plain(name) + "** talebi bıraktı." : "\u270B **" + Look.plain(name) + "** bu taleple ilgileniyor.");
        });
    }

    /** Oyuncu oyunda "Benim" dedi. */
    void verified(Ticket t) {
        store().verified(t.id, t.uuid, t.name);
        desk.work(() -> {
            refresh(t);
            note(t, "\u2705 " + Look.code(t.name) + " oyunda doğruladı: talebi açan hesap onun.");
        });
    }

    private void member(Answer a, Ticket t, Desk.Who who, String user, JsonObject known, boolean add) throws IOException {
        if (!user.matches("\\d{15,21}") || user.equals(bot.self) || !add && user.equals(t.user)) {
            a.text("Yapılamadı", add ? "Kişi anlaşılamadı." : "Talebi açan kişi çıkarılamaz.", Look.GRAY);
            return;
        }
        Http.Reply r = door(t, user, true, add);
        if (!r.ok()) {
            a.text("Yapılamadı", r.code == 403 ? "Botun **Rolleri Yönet** izni yok." : Look.plain(r.error()), Look.RED);
            return;
        }
        a.text(add ? "Eklendi" : "Çıkarıldı", "<@" + user + ">", Look.GREEN);
        String tag = Json.text(Json.child(known, user), "username"), shown = "<@" + user + ">" + (tag.isEmpty() ? "" : " (" + Look.plain(tag) + ")");
        JsonObject m = Look.message(Look.card("destek-bilgi", null, (add ? "\u2795 " + shown + " talebe eklendi" : "\u2796 " + shown + " talepten çıkarıldı") + " (<@" + who.id + ">)", Look.GRAY));
        if (add) {
            m.addProperty("content", "<@" + user + ">");
            m.add("allowed_mentions", Json.object("users", Json.array(user)));
        }
        bot.rest.call("POST", "/channels/" + t.channel + "/messages", m);
    }

    private Http.Reply door(Ticket t, String id, boolean member, boolean add) throws IOException {
        return add ? bot.rest.call("PUT", "/channels/" + t.channel + "/permissions/" + id, Json.object("type", member ? 1 : 0, "allow", String.valueOf(mask(TALK)), "deny", "0"))
                : bot.rest.call("DELETE", "/channels/" + t.channel + "/permissions/" + id, null);
    }

    // ------------------------------------------------------------------ yazisma

    /** Talep kanalina yazildi: acan oyundaysa ona da gider. */
    void received(Ticket t, JsonObject m, String name) {
        String text = Bridge.readable(m);
        if (t.verified() && !text.isEmpty() && !text.startsWith("//") && !Json.text(Json.child(m, "author"), "id").equals(t.user)) {
            plugin.support().news(t, "cevap", "yetkili", Look.cut(name.replaceAll("[\\p{Cntrl}\u00a7]+", "").trim(), 32), "mesaj", text);
        }
    }

    /** Oyundan talep kanalina. Yetkilinin oyunda oldugu yazilmaz: gizli olabilir. */
    void say(Ticket t, String name, boolean staff, String text, Consumer<Boolean> result) {
        desk.work(() -> {
            boolean ok = false;
            try {
                Http.Reply r = bot.rest.call("POST", "/channels/" + t.channel + "/messages",
                        Json.object("content", Look.cut((staff ? "\uD83D\uDEE1\uFE0F **" + Look.plain(name) + "**: " : "\uD83C\uDFAE **" + Look.plain(name) + "** (oyundan): ") + Look.plain(Code.mask(text)), 1990), "allowed_mentions", Json.object("parse", new JsonArray())));
                ok = r.ok();
                if (r.code == 404) {
                    lost(t);
                }
            } finally {
                result.accept(ok);
            }
        });
    }

    // ------------------------------------------------------------------ kapatma

    /** @return bu cagri mi kapatti */
    private boolean close(Ticket t, String by, String reason) throws InterruptedException, ExecutionException, TimeoutException {
        long at = System.currentTimeMillis();
        synchronized (t) {
            if (t.status != Status.ACIK) {
                return false;
            }
            t.status = Status.KAPANIYOR;
        }
        Boolean won = null;
        try {
            won = TicketDesk.<Boolean>wait(r -> store().close(t.id, by, reason, at, r));
        } finally {
            if (won == null) {
                t.status = Status.ACIK;
            }
        }
        if (won == null || !won) {
            return false;
        }
        t.closer = by;
        t.reason = reason;
        t.closed = at;
        plugin.support().news(t, "kapandi", "yetkili", by, "sebep", reason.isEmpty() ? "-" : reason);
        desk.work(() -> finish(t));
        return true;
    }

    void close(Ticket t, String by, String reason, Consumer<Boolean> result) {
        desk.work(() -> {
            boolean ok = false;
            try {
                ok = close(t, by, reason);
            } finally {
                result.accept(ok);
            }
        });
    }

    /**
     * Dokumu kaydeder, acana yollar, kanali siler. Yarida kalirsa sonra kaldigi yerden surer.
     * Yazisma sayfa sayfa okunup gecici dosyaya yazilir, ekler indirilirken yuklenir: hicbiri bellekte toplanmaz.
     */
    private void finish(Ticket t) throws IOException {
        if (!finishing.add(t.id)) {
            return;
        }
        File dir = new File(plugin.getDataFolder(), "gecici"), paper = new File(dir, "destek-" + t.id + ".txt");
        try {
            Files.createDirectories(dir.toPath());
            List<JsonObject> files = new ArrayList<>();
            if (!transcript(t, paper, files)) {
                done(t);
                return;
            }
            Http.Attachment file = new Http.Attachment(paper.getName(), paper);
            String log = rules().log;
            if (!log.isEmpty() && t.log.isEmpty()) {
                Http.Reply r = bot.rest.call("POST", "/channels/" + log + "/messages", Look.message(closed(t, true, false)), file);
                if (!r.ok()) {
                    bot.problem = "Destek talebi #" + t.id + " kayıt kanalına yazılamadı, kanalı silinmedi: " + r.error();
                    if (warned.add(t.id)) {
                        plugin.getLogger().warning("Discord botu: " + bot.problem);
                        note(t, "\uD83D\uDD12 Talep kapandı ama döküm kayıt kanalına yazılamadı. Kanal, kayıt kanalı düzelince silinecek.");
                    }
                    return;
                }
                t.log = log + "/" + Json.text(r.json(), "id");
                for (JsonObject x : files) {
                    attach(log, x, "#" + t.id + " ");
                }
                // Dosyalar da tasininca yazilir: yarida kalirsa eksik kanit yerine ikinci kopya olsun
                store().logged(t.id, t.log);
            }
            if (rules().whisper && !t.user.isEmpty() && told.add(t.id)) {
                boolean more = rules().whisperFiles && !files.isEmpty();
                JsonObject e = closed(t, false, more);
                String room = bot.room(t.user);
                // Ozel mesajlari kapaliysa dosyalar da gonderilmez
                if (!room.isEmpty() && bot.rest.call("POST", "/channels/" + room + "/messages", rules().rating && !t.closer.isEmpty() ? Look.message(e, stars(t.id)) : Look.message(e), file).ok() && more) {
                    for (JsonObject x : files) {
                        attach(room, x, "");
                    }
                }
            }
            Http.Reply r = bot.rest.call("DELETE", "/channels/" + t.channel, null);
            if (r.ok() || r.code == 404) {
                done(t);
            } else {
                bot.problem = "Destek talebi kanalı silinemedi: " + (r.code == 403 ? "botun Kanalları Yönet izni yok" : r.error());
            }
        } finally {
            Files.deleteIfExists(paper.toPath());
            finishing.remove(t.id);
        }
    }

    private static String clock(long ms) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(ms));
    }

    private static void person(Map<String, String> people, JsonObject user) {
        String shown = Json.text(user, "global_name");
        people.put(Json.text(user, "id"), shown.isEmpty() ? Json.text(user, "username") : shown);
    }

    private static String named(Map<String, String> people, String text) {
        String s = text;
        for (Map.Entry<String, String> e : people.entrySet()) {
            if (!e.getKey().isEmpty()) {
                s = s.replace("<@" + e.getKey() + ">", "@" + e.getValue()).replace("<@!" + e.getKey() + ">", "@" + e.getValue());
            }
        }
        return s;
    }

    /** @return kanal yoksa false */
    private boolean transcript(Ticket t, File to, List<JsonObject> files) throws IOException {
        // Etiketlerdeki numaralarin adi; botun yazdiklarinda iletide gelmez
        Map<String, String> people = new HashMap<>();
        people.put(t.user, t.account);
        people.put(t.ownerId, t.owner);
        try (Writer w = Files.newBufferedWriter(to.toPath(), StandardCharsets.UTF_8)) {
            w.write(heading(t));
            String after = t.channel;
            for (int i = 0; i < PAGES; i++) {
                Http.Reply r = bot.rest.call("GET", "/channels/" + t.channel + "/messages?limit=100&after=" + after, null);
                if (r.code == 404) {
                    return false;
                }
                JsonElement page = Http.parse(r.body);
                if (r.code == 403) {
                    w.write("[Yazışma okunamadı: botun Mesaj Geçmişini Oku izni yok]\r\n");
                    break;
                }
                if (!r.ok() || page == null || !page.isJsonArray()) {
                    // Eksik dokumle kanal silinirse yazisma kaybolur: sonra bastan denenir
                    nextSweep = System.currentTimeMillis() + 60_000L;
                    throw new IOException("yazisma okunamadi: " + r.error());
                }
                JsonArray said = page.getAsJsonArray();
                for (JsonElement e : said) {
                    person(people, Json.child(e.getAsJsonObject(), "author"));
                    Json.list(e.getAsJsonObject(), "mentions").forEach(x -> person(people, x.getAsJsonObject()));
                }
                // Sayfa yeniden eskiye gelir
                for (int k = said.size() - 1; k >= 0; k--) {
                    line(t, w, said.get(k).getAsJsonObject(), people, files);
                }
                if (said.size() < 100) {
                    break;
                }
                after = Json.text(said.get(0).getAsJsonObject(), "id");
            }
        }
        return true;
    }

    private String heading(Ticket t) {
        Topic x = rules().topics.get(t.topic);
        StringBuilder b = new StringBuilder("\uFEFFDestek talebi #" + t.id + " - " + (x == null ? t.topic : x.name) + "\r\n");
        b.append("Oyuncu   : ").append(t.name).append(t.verified() ? " (doğrulandı)" : " (doğrulanmadı)").append("\r\n");
        if (!t.account.isEmpty()) {
            b.append("Discord  : ").append(t.account).append(" (").append(t.user).append(")\r\n");
        }
        if (!t.target.isEmpty()) {
            b.append("Şikayet  : ").append(t.target).append("\r\n");
        }
        b.append("Açıldı   : ").append(clock(t.time)).append("\r\nKapandı  : ").append(clock(t.closed)).append(t.closer.isEmpty() ? "" : ", " + Look.brand(t.closer)).append("\r\n");
        if (!t.reason.isEmpty()) {
            b.append("Sonuç    : ").append(t.reason.replaceAll("\\s+", " ")).append("\r\n");
        }
        return b.append("Açıklama : ").append(t.text.replaceAll("\\R", "\r\n           ")).append("\r\n\r\n").toString();
    }

    private void line(Ticket t, Writer w, JsonObject m, Map<String, String> people, List<JsonObject> files) throws IOException {
        if (Json.text(m, "id").equals(t.card)) {
            return;
        }
        JsonObject author = Json.child(m, "author");
        String text = Bridge.names(m, named(people, Json.text(m, "content")));
        for (JsonElement e : Json.list(m, "embeds")) {
            String more = Bridge.names(m, named(people, Json.text(e.getAsJsonObject(), "description")));
            text += text.isEmpty() || more.isEmpty() ? more : "\n" + more;
        }
        boolean ours = Json.text(author, "id").equals(bot.self);
        if (ours) {
            // Discord bicimlendirmesine karsi konan isaretler
            text = text.replace("\u200b", "").replaceAll("\\\\([^\\w\\s])", "$1");
        }
        long at;
        try {
            at = OffsetDateTime.parse(Json.text(m, "timestamp")).toInstant().toEpochMilli();
        } catch (DateTimeParseException e) {
            at = said(Json.text(m, "id"));
        }
        w.append('[').append(clock(at)).append("] ").append(ours ? Look.name() : people.getOrDefault(Json.text(author, "id"), "?")).append(": ").append(Code.mask(text).replaceAll("\\R", "\r\n    ")).append("\r\n");
        for (JsonElement f : Json.list(m, "attachments")) {
            JsonObject x = f.getAsJsonObject();
            w.append("    [dosya] ").append(Json.text(x, "filename")).append("\r\n");
            if (files.size() < KEPT) {
                files.add(Json.object("filename", Json.text(x, "filename"), "url", Json.text(x, "url"), "size", Json.number(x, "size", 0)));
            }
        }
    }

    /** Kapanan talebin karti. @param staff kayit kanali icin mi */
    private JsonObject closed(Ticket t, boolean staff, boolean files) {
        JsonObject e = Look.card(staff ? "destek-kapandi" : "destek-ozel", "\uD83D\uDD12 " + title(t), staff ? Look.lines(Look.cut(t.text, 1500)) : "Talebin kapatıldı. Yazışmanın dökümü ekte" + (files ? ", dosyalar altında." : "."), Look.GRAY);
        if (staff) {
            Look.field(e, "Oyuncu", Look.code(t.name) + (t.verified() ? " \u2705" : ""));
            Look.field(e, "Discord", t.user.isEmpty() ? "Oyundan" : "<@" + t.user + "> " + Look.plain(t.account));
            if (!t.target.isEmpty()) {
                Look.field(e, "Şikayet edilen", Look.code(t.target));
            }
            Look.field(e, "İlgilenen", t.owner.isEmpty() ? "-" : Look.plain(t.owner));
        }
        Look.field(e, "Kapatan", t.closer.isEmpty() ? "-" : Look.plain(t.closer));
        Look.field(e, "Açıldı", "<t:" + t.time / 1000 + ":R>");
        if (!t.reason.isEmpty()) {
            Look.wide(e, "Sonuç", Look.lines(t.reason));
        }
        if (t.stars > 0) {
            Look.field(e, "Puan", star(t.stars));
        }
        Look.time(e, t.closed);
        return e;
    }

    /** Dosyayi kanala yeniden yukler: eski adresi kisa sure sonra, kanal silinince gecersiz olur. Buyukse yalniz adresi yazilir. */
    private void attach(String channel, JsonObject f, String before) throws IOException {
        String name = Json.text(f, "filename"), url = Json.text(f, "url");
        String safe = name.replaceAll("[^\\p{L}\\p{N}._ -]", "_");
        safe = safe.isEmpty() ? "dosya" : safe.length() > 80 ? safe.substring(safe.length() - 80) : safe;
        int size = Json.number(f, "size", 0);
        JsonObject m = Json.object("content", Look.cut(before + "\uD83D\uDCCE " + Look.code(safe), 300), "allowed_mentions", Json.object("parse", new JsonArray()));
        if (size > 0 && size <= FILE && Http.ours(url)) {
            try {
                if (bot.rest.call("POST", "/channels/" + channel + "/messages", m, Http.Attachment.remote(safe, url, size)).ok()) {
                    return;
                }
            } catch (IOException e) {
                // Aktarma yarida kaldi: baglantisi kalsin
                bot.problem = "Destek dosyası aktarılamadı: " + Http.why(e, false);
            }
        }
        if (Http.ours(url)) {
            m.addProperty("content", Look.cut(before + "\uD83D\uDCCE " + Look.code(safe) + (size > FILE ? " (büyük dosya" : " (yüklenemedi") + ", bağlantı kısa süre sonra geçersiz olur): " + url, 1990));
            bot.rest.call("POST", "/channels/" + channel + "/messages", m);
        }
    }

    // ------------------------------------------------------------------ puan ve listeler

    private static String star(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append('\u2B50');
        }
        return b.toString();
    }

    private static JsonObject stars(long id) {
        Object[] row = new Object[5];
        for (int i = 1; i <= 5; i++) {
            row[i - 1] = Look.button(Look.GRAY_BUTTON, String.valueOf(i), "\u2B50", "destek|" + id + "|puan" + i);
        }
        return Look.row(row);
    }

    private void rate(Answer a, Desk.Who who, long id, String what) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        int n = what.matches("puan[1-5]") ? what.charAt(4) - '0' : 0;
        Ticket t = n == 0 ? null : TicketDesk.<Ticket>wait(r -> store().rate(id, who.id, n, r));
        if (t == null) {
            a.text("Puan kaydedilemedi", "Bu talebi daha önce puanlamış olabilirsin.", Look.GRAY);
            return;
        }
        a.message(Look.message(Look.embed("Teşekkürler!", "#" + id + " numaralı talep: " + star(n), Look.GREEN)));
        if (!t.log.isEmpty()) {
            bot.edit(t.log, Look.message(closed(t, true, false)));
        }
    }

    private void show(Answer a, Desk.Who who) throws IOException {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Ticket t : all()) {
            if (!staff(who, t.topic)) {
                continue;
            }
            String line = "**#" + t.id + "** <#" + t.channel + "> " + Look.plain(t.name) + ", <t:" + t.time / 1000 + ":R>" + (t.owner.isEmpty() ? ", **bekliyor**" : ", " + Look.plain(t.owner)) + "\n";
            n++;
            if (b.length() + line.length() < 3900) {
                b.append(line);
            }
        }
        a.text("Açık talepler: " + n, n == 0 ? "Bekleyen talep yok." : b.toString(), n == 0 ? Look.GREEN : Look.AMBER);
    }

    private void scores(Answer a) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        List<Tickets.Score> all = TicketDesk.<List<Tickets.Score>>wait(r -> store().scores(System.currentTimeMillis() - 30 * 86_400_000L, r));
        if (all == null) {
            a.text("Okunamadı", "Veritabanına ulaşılamıyor, birazdan yeniden dene.", Look.GRAY);
            return;
        }
        StringBuilder b = new StringBuilder();
        for (Tickets.Score s : all) {
            b.append("**").append(Look.plain(s.name)).append("**: ").append(s.closed).append(" talep").append(s.rated == 0 ? "" : ", \u2B50 " + String.format(Locale.ROOT, "%.1f", s.stars) + " (" + s.rated + " puan)").append('\n');
        }
        a.text("Son 30 günde kapatılan talepler", b.length() == 0 ? "Henüz yok." : b.toString(), Look.RED);
    }

    // ------------------------------------------------------------------ kurulum

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\\\\n", "\\n").replaceAll("\\R", "\\\\n").replaceAll("\\p{Cntrl}", " ") + "\"";
    }

    /** Ayar yenilenir; mesaj okuma ilk kez gerekiyorsa bot yeniden baglanir. */
    private void apply() {
        desk.later(() -> Sched.later(plugin, plugin.discord()::reload, 1), 800);
    }

    private String missing() {
        List<String> p = problems();
        return p.isEmpty() ? "" : "\n\n\u26A0\uFE0F " + String.join("\n\u26A0\uFE0F ", p);
    }

    private void place(Answer a, JsonObject i, JsonObject options) throws IOException {
        String channel = Json.text(i, "channel_id"), title = Json.text(options, "baslik").trim(), text = Json.text(options, "metin").trim();
        boolean ok = plugin.saveTicket(null, "panel-kanal", quote(channel)) && (title.isEmpty() || plugin.saveTicket(null, "panel-baslik", quote(title))) && (text.isEmpty() || plugin.saveTicket(null, "panel-metin", quote(text)));
        if (!ok) {
            a.text("Kaydedilemedi", "destek.yml yazılamadı, ayrıntısı sunucu konsolunda.", Look.RED);
            return;
        }
        a.text("\u2705 Talep listesi bu kanala geliyor", "Birkaç saniye içinde görünür. Talepleri görecek roller: `/destek rol`, dökümlerin gideceği kanal: `/destek kanal`" + missing(), Look.GREEN);
        apply();
    }

    private void rooms(Answer a, JsonObject options) throws IOException {
        String parent = Json.text(options, "kategori"), log = Json.text(options, "kayit");
        if (parent.isEmpty() && log.isEmpty()) {
            TicketRules r = rules();
            a.text("Destek kanalları", "Liste: " + (r.panel.isEmpty() ? "yok" : "<#" + r.panel + ">") + "\nKategori: " + (r.parent.isEmpty() ? "bot kendisi açar" : "<#" + r.parent + ">")
                    + "\nKayıt: " + (r.log.isEmpty() ? "yok, dökümler saklanmıyor" : "<#" + r.log + ">"), Look.GRAY);
            return;
        }
        if (!parent.isEmpty() && !plugin.saveTicket(null, "kategori", quote(parent)) || !log.isEmpty() && !plugin.saveTicket(null, "kayit-kanal", quote(log))) {
            a.text("Kaydedilemedi", "destek.yml yazılamadı, ayrıntısı sunucu konsolunda.", Look.RED);
            return;
        }
        a.text("\u2705 Kaydedildi", (parent.isEmpty() ? "" : "Yeni talepler <#" + parent + "> altında açılacak.\n") + (log.isEmpty() ? "" : "Dökümler <#" + log + "> kanalına gidecek. Bu kanalı yalnızca yetkililer görmeli."), Look.GREEN);
        apply();
    }

    private void role(Answer a, JsonObject options) throws IOException {
        String id = Json.text(options, "rol"), wanted = Json.text(options, "konu").trim();
        TicketRules r = rules();
        Topic topic = null;
        for (Topic t : r.topics.values()) {
            topic = t.id.equalsIgnoreCase(wanted) || t.name.equalsIgnoreCase(wanted) ? t : topic;
        }
        if (!wanted.isEmpty() && topic == null || !id.matches("\\d{15,21}") || id.equals(bot.guild)) {
            a.text("Yapılamadı", id.equals(bot.guild) ? "@everyone eklenirse talepleri herkes görür." : "Böyle bir konu yok.", Look.GRAY);
            return;
        }
        Set<String> now = new LinkedHashSet<>(topic == null ? r.roles : topic.roles);
        boolean add = now.add(id);
        if (!add) {
            now.remove(id);
        }
        if (!plugin.saveTicket(topic == null ? null : topic.id, topic == null ? "gorecek-roller" : "roller", TicketRules.list(now))) {
            a.text("Kaydedilemedi", "destek.yml yazılamadı, ayrıntısı sunucu konsolunda.", Look.RED);
            return;
        }
        Set<String> seen = viewers(topic == null ? null : rules().topics.get(topic.id));
        StringBuilder b = new StringBuilder((add ? "<@&" + id + "> eklendi." : "<@&" + id + "> çıkarıldı.") + "\n\n" + (topic == null ? "Talepleri" : "**" + Look.plain(topic.name) + "** taleplerini") + " şimdi görenler: ");
        seen.forEach(x -> b.append("<@&").append(x).append("> "));
        b.append(seen.isEmpty() ? "yalnızca Discord yöneticileri" : "ve Discord yöneticileri");
        if (topic == null && rules().topics.values().stream().anyMatch(t -> !t.roles.isEmpty())) {
            b.append("\nKendi rolü olan konuları yalnızca o roller görür.");
        }
        a.text("\u2705 Kaydedildi", b + missing(), Look.GREEN);
        // Acik talepler de hemen uysun
        desk.work(() -> {
            for (Ticket t : all()) {
                door(t, id, false, viewers(rules().topics.get(t.topic)).contains(id));
            }
        });
    }
}
