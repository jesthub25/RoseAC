package org.jestron.roseac.violation;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.BanRules;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * RoseAC'nin kendi yasak sistemi. Kararlar bellekten verilir, her degisiklik arka planda veritabanina yazilir; yazilamazsa
 * yazilana kadar yeniden denenir. Ortak MySQL'de diger sunucularin yasaklari birkac saniyede buraya da gelir.
 */
public final class Bans {

    /** Suresi dolan yasagin kaldirma sebebi. */
    static final String EXPIRED = "Süresi doldu";
    private static final long BEAT = 3_000L;
    private static final long SYNC = 10_000L;
    /** Sunucu kapaliyken dolan yasaklar acilista toplu haber olmasin. */
    private static final long NEWS = 86_400_000L;

    private final RoseAC plugin;
    private final BanBook book = new BanBook();
    private final CountDownLatch first = new CountDownLatch(1);
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "RoseAC-yasak");
        t.setDaemon(true);
        return t;
    });
    /** Henuz veritabanina yazilmamis degisiklikler ve yazilinca yapilacak is. */
    private final Map<Ban, Runnable> dirty = Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile Store store;
    private volatile String place = "";
    private volatile boolean loaded;
    private volatile String problem = "";
    private long lastSync;
    private long lastError;
    private boolean swept;
    private final Map<String, Long> tries = Collections.synchronizedMap(new LinkedHashMap<>());

    public Bans(RoseAC plugin) {
        this.plugin = plugin;
        use(plugin.settings());
        worker.scheduleWithFixedDelay(this::beat, 0, BEAT, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------------ depo

    private File file() {
        return new File(plugin.getDataFolder(), "yasaklar.db");
    }

    private void use(Settings s) {
        boolean mysql = s.database.equals("mysql");
        place = where(s);
        store = mysql ? Store.mysql(s.mysqlHost, s.mysqlPort, s.mysqlDatabase, s.mysqlUser, s.mysqlPassword, 0, 0).forBans() : Store.bans(file());
    }

    private static String where(Settings s) {
        return !s.database.equals("mysql") ? "" : s.mysqlHost + ":" + s.mysqlPort + "/" + s.mysqlDatabase + "|" + s.mysqlUser + "|" + s.mysqlPassword.hashCode();
    }

    /** Ayarlar yenilendi: veritabani degistiyse oradan devam edilir. */
    public void reload() {
        Settings s = plugin.settings();
        if (where(s).equals(place)) {
            return;
        }
        submit(() -> {
            save();
            store.close();
            use(s);
            loaded = false;
            // Yazilamamis olanlar kalir, digerleri yeni yerden okunur
            synchronized (dirty) {
                for (Ban b : book.all()) {
                    if (!dirty.containsKey(b)) {
                        book.remove(b);
                    }
                }
            }
            beat();
        });
    }

    private BanTable table() throws SQLException, ClassNotFoundException, IOException {
        return new BanTable(store.connect(), store.shared());
    }

    private void beat() {
        try {
            if (!loaded) {
                load();
            }
            save();
            expire();
            long now = System.currentTimeMillis();
            if (store.shared() && now - lastSync >= SYNC) {
                lastSync = now;
                sync();
            }
            problem = "";
        } catch (SQLException | ClassNotFoundException | IOException | RuntimeException e) {
            error(e);
        } finally {
            first.countDown();
        }
    }

    private void load() throws SQLException, ClassNotFoundException, IOException {
        BanTable t = table();
        if (store.shared() && file().isFile() && t.empty()) {
            move(t);
        }
        int n = 0;
        for (Ban b : t.active(System.currentTimeMillis())) {
            if (book.player(b.uuid, b.name, System.currentTimeMillis()) == null || b.address()) {
                book.add(b);
                n++;
            }
        }
        boolean late = first.getCount() == 0;
        loaded = true;
        lastSync = System.currentTimeMillis();
        if (n > 0) {
            plugin.getLogger().info("Yasaklar okundu: " + n);
        }
        if (late) {
            // Veritabani gec acildi: arada giren yasakli cikarilir
            book.all().forEach(this::enforce);
        }
    }

    /** Dosyadan MySQL'e gecis: eski yasaklar kaybolmasin. */
    private void move(BanTable to) throws SQLException, ClassNotFoundException, IOException {
        Store old = Store.bans(file());
        try {
            List<Ban> all = new BanTable(old.connect(), false).all();
            for (Ban b : all) {
                b.id = 0;
                to.save(b);
            }
            plugin.getLogger().info("yasaklar.db içindeki " + all.size() + " kayıt MySQL'e taşındı.");
        } finally {
            old.close();
        }
    }

    private void save() {
        List<Ban> list;
        synchronized (dirty) {
            list = new ArrayList<>(dirty.keySet());
        }
        for (Ban b : list) {
            Runnable done = dirty.get(b);
            try {
                String removed = b.removedBy;
                table().save(b);
                synchronized (dirty) {
                    // Yazilirken kaldirildiysa bir daha yazilir
                    if (dirty.get(b) == done && Objects.equals(removed, b.removedBy)) {
                        dirty.remove(b);
                    }
                }
                if (done != null) {
                    done.run();
                }
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
                return;
            }
        }
    }

    private void expire() throws SQLException, ClassNotFoundException, IOException {
        long now = System.currentTimeMillis();
        if (book.expired(now).isEmpty() && swept) {
            return;
        }
        swept = true;
        BanTable t = table();
        for (Ban b : t.due(now)) {
            if (t.expire(b, EXPIRED) && now - b.until < NEWS) {
                b.removedBy = Ban.SELF;
                b.removedReason = EXPIRED;
                b.removedAt = b.until;
                plugin.discord().unban(b, true);
            }
        }
    }

    /** Ortak veritabaninda baska sunucunun verdigi ve kaldirdigi yasaklar. */
    private void sync() throws SQLException, ClassNotFoundException, IOException {
        BanTable t = table();
        Set<Long> ids = t.activeIds(System.currentTimeMillis());
        for (Ban b : book.all()) {
            if (b.id != 0 && !ids.remove(b.id) && !dirty.containsKey(b)) {
                book.remove(b);
            }
        }
        for (long id : ids) {
            Ban b = t.get(id);
            long now = System.currentTimeMillis();
            if (b != null && b.active(now) && !waiting(id) && (b.address() ? book.address(b.ip, now) : book.player(b.uuid, b.name, now)) == null) {
                book.add(b);
                enforce(b);
            }
        }
    }

    /** Burada kaldirildi ama henuz yazilmadi. */
    private boolean waiting(long id) {
        synchronized (dirty) {
            for (Ban b : dirty.keySet()) {
                if (b.id == id) {
                    return true;
                }
            }
        }
        return false;
    }

    private void error(Exception e) {
        problem = String.valueOf(e.getMessage());
        long now = System.currentTimeMillis();
        if (now - lastError > 60_000) {
            lastError = now;
            plugin.getLogger().warning("Yasak veritabanına ulaşılamadı, yeniden denenecek (yasaklar bellekte geçerli): " + e);
        }
    }

    private void submit(Runnable r) {
        try {
            worker.execute(() -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    error(e);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
    }

    public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) {
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        save();
        store.close();
    }

    // ------------------------------------------------------------------ sorgu

    /** Son veritabani hatasi; yoksa bos. */
    public String problem() {
        return problem;
    }

    /** Oyuncunun yururlukteki yasagi; yoksa null. */
    public Ban of(String name) {
        return book.player(null, name, System.currentTimeMillis());
    }

    /** Yururluktekiler, yeniden eskiye. */
    public List<Ban> list() {
        long now = System.currentTimeMillis();
        List<Ban> out = new ArrayList<>(book.all());
        out.removeIf(b -> !b.active(now));
        out.sort((x, y) -> Long.compare(y.time, x.time));
        return out;
    }

    /** Oyuncunun butun yasaklari, yeniden eskiye; okunamazsa null. Sonuc yasak is parcaciginda gelir. */
    public void history(String name, Consumer<List<Ban>> result) {
        submit(() -> {
            save();
            List<Ban> out = null;
            try {
                Ban now = of(name);
                Player p = Bukkit.getPlayerExact(name);
                out = table().history(name, now != null && now.known() ? now.uuid : p != null ? p.getUniqueId().toString() : null);
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(out);
        });
    }

    // ------------------------------------------------------------------ degistirme

    static String address(Player p) {
        InetSocketAddress a = p.getAddress();
        return a == null || a.getAddress() == null ? "" : a.getAddress().getHostAddress();
    }

    /**
     * Sunucunun kendi agi: oyuncularin gercek adresi iletilmeyen vekil (BungeeCord) arkasinda herkes ayni adresten gorunur.
     * Boyle bir adres yasaklanmaz ve yan hesap sayilmaz.
     */
    static boolean local(String ip) {
        if (!ip.matches("[0-9a-fA-F.:]+")) {
            return true;
        }
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress() || a.getAddress().length == 16 && (a.getAddress()[0] & 0xFE) == 0xFC;
        } catch (UnknownHostException e) {
            return true;
        }
    }

    /** Eskisinin yerine gecer. @param saved veritabanina yazilinca, yasak is parcaciginda; null olabilir */
    void add(Ban b, Runnable saved) {
        long now = System.currentTimeMillis();
        Ban old = b.address() ? book.address(b.ip, now) : book.player(b.known() ? b.uuid : null, b.name, now);
        if (old != null) {
            end(old, b.by, "Yeni yasak verildi");
        }
        dirty.put(b, saved);
        book.add(b);
        submit(this::save);
    }

    private void end(Ban b, String by, String why) {
        b.removedAt = System.currentTimeMillis();
        b.removedReason = why;
        b.removedBy = by;
        dirty.put(b, null);
        book.remove(b);
    }

    /** @param what oyuncu adi, IP adresi ya da #numara. @return kaldirilanlar */
    List<Ban> remove(String what, String by, String why) {
        long now = System.currentTimeMillis();
        List<Ban> out = new ArrayList<>();
        for (Ban b : book.all()) {
            if (b.active(now) && (b.name.equalsIgnoreCase(what) || b.address() && b.ip.equals(what) || b.id != 0 && what.equals("#" + b.id))) {
                end(b, by, why);
                out.add(b);
            }
        }
        if (!out.isEmpty()) {
            submit(this::save);
        }
        return out;
    }

    /** Sunucunun kendi listesindeki yasaklar bir kez iceri alinir. Ana is parcaciginda, acilista. */
    @SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
    public void adopt() {
        List<Ban> found = new ArrayList<>();
        for (BanList.Type type : new BanList.Type[]{BanList.Type.NAME, BanList.Type.IP}) {
            boolean ip = type == BanList.Type.IP;
            try {
                BanList list = Bukkit.getBanList(type);
                for (BanEntry e : (Collection<BanEntry>) (Collection) list.getBanEntries()) {
                    String target = String.valueOf(e.getTarget());
                    if (!ip && !Staff.valid(target) || e.getExpiration() != null && e.getExpiration().getTime() < System.currentTimeMillis()) {
                        continue;
                    }
                    Ban b = new Ban(ip ? Ban.ADDRESS : null, ip ? "" : target, ip ? target : "", e.getReason() == null ? "" : e.getReason(),
                            e.getSource() == null || e.getSource().isEmpty() ? "?" : e.getSource(), "Sunucu listesi", e.getCreated() == null ? System.currentTimeMillis() : e.getCreated().getTime(), 0);
                    b.until = e.getExpiration() == null ? 0 : e.getExpiration().getTime();
                    found.add(b);
                }
            } catch (RuntimeException | LinkageError x) {
                plugin.getLogger().warning("Sunucunun yasak listesi okunamadı: " + x);
            }
        }
        if (found.isEmpty()) {
            return;
        }
        submit(() -> {
            if (!loaded) {
                return;
            }
            int n = 0;
            for (Ban b : found) {
                long now = System.currentTimeMillis();
                if ((b.address() ? book.address(b.ip, now) : book.player(null, b.name, now)) == null) {
                    dirty.put(b, null);
                    book.add(b);
                    n++;
                }
            }
            if (n > 0) {
                plugin.getLogger().info("Sunucunun yasak listesinden " + n + " kayıt RoseAC'ye alındı.");
                save();
            }
        });
    }

    /**
     * Sunucunun kendi listesinde de varsa oradan silinir; yoksa affedilen yine giremez. Listeye tek tek bakilir:
     * adi sormak, taninmayan oyuncuda Mojang'i bekletirdi.
     *
     * @return var miydi
     */
    @SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
    static boolean pardon(String what, boolean ip) {
        boolean found = false;
        try {
            BanList list = Bukkit.getBanList(ip ? BanList.Type.IP : BanList.Type.NAME);
            for (BanEntry e : new ArrayList<BanEntry>((Collection) list.getBanEntries())) {
                if (what.equalsIgnoreCase(String.valueOf(e.getTarget()))) {
                    Compat.pardon(list, e);
                    found = true;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            return found;
        }
        return found;
    }

    // ------------------------------------------------------------------ kapida

    /** Oyuncunun gordugu ekran. @param check yakalayan kontrol ya da bos */
    public String screen(Ban b, String check) {
        long now = System.currentTimeMillis();
        String none = plugin.messages().text("yasak.suresiz");
        return plugin.messages().text(b.address() ? "yasak.ekran-ip" : "ban.mesaj", "sebep", b.reason, "sure", b.until == 0 ? none : Punishments.format(b.length()),
                "kalan", b.until == 0 ? none : Punishments.format(Math.max(60_000L, b.left(now))), "bitis", b.until == 0 ? none : date(b.until), "tarih", date(b.time),
                "yetkili", b.by, "no", b.id == 0 ? "-" : b.id, "kontrol", check, "oyuncu", b.name);
    }

    public static String date(long time) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(time));
    }

    /**
     * Giris is parcaciginda cagrilir.
     *
     * @param trusted yetkili: IP yasagi ona islemez
     * @return atilma ekrani; girebilirse null
     */
    public String check(UUID id, String name, String ip, boolean trusted) {
        try {
            if (!first.await(8, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Yasaklar henüz okunamadı: " + name);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long now = System.currentTimeMillis();
        String uuid = id.toString();
        Ban b = book.player(uuid, name, now);
        if (b != null && !b.known()) {
            book.learn(b, uuid);
            dirty.put(b, null);
        }
        if (b == null && !trusted) {
            b = book.address(ip, now);
        }
        BanRules rules = plugin.banRules();
        if (b != null) {
            if (rules.tellTries && news("d|" + name.toLowerCase(Locale.ROOT), 300_000L)) {
                plugin.alerts().staff(plugin.messages().text("yasak.denedi", "oyuncu", name, "sebep", b.reason, "kalan", b.until == 0 ? plugin.messages().text("yasak.suresiz") : Punishments.format(b.left(now))));
            }
            return screen(b, "");
        }
        if (rules.neighbours == BanRules.Neighbours.KAPALI || trusted || local(ip)) {
            return null;
        }
        Ban other = book.neighbour(ip, uuid, name, now);
        if (other == null) {
            return null;
        }
        boolean stop = rules.neighbours == BanRules.Neighbours.ENGELLE;
        if (news("y|" + name.toLowerCase(Locale.ROOT), 600_000L)) {
            plugin.alerts().staff(plugin.messages().text(stop ? "yasak.yan-hesap-engel" : "yasak.yan-hesap", "oyuncu", name, "yasakli", other.name, "sebep", other.reason));
            plugin.discord().neighbour(name, other, stop);
        }
        return stop ? plugin.messages().text("yasak.ekran-yan-hesap", "yasakli", other.name) : null;
    }

    /** Ayni haber arka arkaya verilmesin. */
    private boolean news(String key, long every) {
        long now = System.currentTimeMillis();
        synchronized (tries) {
            tries.values().removeIf(t -> now - t > 600_000L);
            Long last = tries.get(key);
            if (last != null && now - last < every) {
                return false;
            }
            tries.put(key, now);
            return true;
        }
    }

    /** Baska sunucudan gelen ya da gec okunan yasak: oyuncu buradaysa cikarilir. */
    private void enforce(Ban b) {
        Sched.later(plugin, () -> remove(b, ""), 1);
    }

    /** Oyundaysa ekrani gosterip atar. Ana (Folia'da genel) is parcaciginda. */
    void remove(Ban b, String check) {
        for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            boolean him = b.address() ? address(p).equals(b.ip) && !p.hasPermission("roseac.bakim")
                    : b.known() ? p.getUniqueId().toString().equals(b.uuid) : p.getName().equalsIgnoreCase(b.name);
            if (him) {
                String text = screen(b, check);
                Sched.player(plugin, p, () -> p.kickPlayer(text));
            }
        }
    }

    /** Yasagi verir ve oyundaysa atar; ekranda numara gorunsun diye en cok yarim saniye beklenir. */
    void place(Ban b, String check) {
        AtomicBoolean once = new AtomicBoolean();
        Runnable kick = () -> {
            if (once.compareAndSet(false, true)) {
                remove(b, check);
            }
        };
        if (plugin.isEnabled()) {
            add(b, () -> Sched.later(plugin, kick, 1));
            Sched.later(plugin, kick, 10);
        } else {
            add(b, null);
        }
        if (!b.address()) {
            pardon(b.name, false);
        }
    }
}
