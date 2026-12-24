package org.jestron.roseac.violation;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Yasak ve susturma kayitlari. Kararlar bellekten verilir, her degisiklik arka planda veritabanina yazilir; yazilamazsa
 * yazilana kadar yeniden denenir. Ortak MySQL'de diger sunucularin kayitlari birkac saniyede buraya da gelir.
 */
abstract class Ledger {

    /** Suresi dolan yasagin kaldirma sebebi. */
    static final String EXPIRED = "Süresi doldu";
    private static final long BEAT = 3_000L;
    private static final long SYNC = 10_000L;
    /** Sunucu kapaliyken dolan yasaklar acilista toplu haber olmasin. */
    private static final long NEWS = 86_400_000L;

    final RoseAC plugin;
    /** Veritabanindaki tablo. */
    private final String table;
    /** Iletilerdeki ad: "Yasak", "Susturma". */
    private final String word;
    final BanBook book = new BanBook();
    final CountDownLatch first = new CountDownLatch(1);
    private final ScheduledExecutorService worker;
    /** Henuz veritabanina yazilmamis degisiklikler ve yazilinca yapilacak is. */
    final Map<Ban, Runnable> dirty = Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile Store store;
    private volatile String place = "";
    volatile boolean loaded;
    private volatile String problem = "";
    private long lastSync;
    private long lastError;
    private boolean swept;

    Ledger(RoseAC plugin, String table, String word) {
        this.plugin = plugin;
        this.table = table;
        this.word = word;
        this.worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RoseAC-" + word.toLowerCase(Locale.ROOT));
            t.setDaemon(true);
            return t;
        });
    }

    /** Ayni veritabaninda baska bir is. */
    interface Work<T> {
        T run(Connection c, boolean mysql) throws SQLException;
    }

    /** Bekleyenler yazildiktan sonra calisir; ulasilamazsa sonuc null. Sonuc yasak is parcaciginda gelir. */
    final <T> void query(Work<T> w, Consumer<T> result) {
        submit(() -> {
            save();
            T out = null;
            try {
                out = w.run(store.connect(), store.shared());
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(out);
        });
    }

    /** Alt sinif kurulduktan sonra cagrilir. */
    final void start() {
        use(plugin.settings());
        worker.scheduleWithFixedDelay(this::beat, 0, BEAT, TimeUnit.MILLISECONDS);
    }

    // ------------------------------------------------------------------ depo

    /** Tablo acildi, henuz okunmadi: eski kayitlar iceri alinabilir. */
    void opened(BanTable t) throws SQLException, ClassNotFoundException, IOException {
    }

    /** Baska sunucudan geldi ya da veritabani gec acildigi icin sonradan ogrenildi. */
    abstract void arrived(Ban b);

    /** Bu sunucunun belleginde suresi doldu; ortak veritabaninda her sunucuda cagrilir. */
    void ended(Ban b) {
    }

    /** Yerine yenisi verildi ya da baska sunucu kaldirdi. */
    void gone(Ban b, String how) {
    }

    /** Suresi doldu ve kapatildi; ortak veritabaninda yalniz bir sunucuda cagrilir. */
    abstract void lapsed(Ban b);

    private File file() {
        return new File(plugin.getDataFolder(), table.equals(BanTable.NAME) ? "yasaklar.db" : "susturmalar.db");
    }

    private void use(Settings s) {
        boolean mysql = s.database.equals("mysql");
        place = where(s);
        store = mysql ? Store.mysql(s.mysqlHost, s.mysqlPort, s.mysqlDatabase, s.mysqlUser, s.mysqlPassword, 0, 0).ledger(table) : Store.ledger(file(), table);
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
        return new BanTable(store.connect(), store.shared(), table);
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
        opened(t);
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
            plugin.getLogger().info(word + " kayıtları okundu: " + n);
        }
        if (late) {
            book.all().forEach(this::arrived);
        }
    }

    /** Dosyadan MySQL'e gecis: eski yasaklar kaybolmasin. */
    private void move(BanTable to) throws SQLException, ClassNotFoundException, IOException {
        Store old = Store.ledger(file(), table);
        try {
            List<Ban> all = new BanTable(old.connect(), false, table).all();
            for (Ban b : all) {
                b.id = 0;
                to.save(b);
            }
            plugin.getLogger().info(file().getName() + " içindeki " + all.size() + " kayıt MySQL'e taşındı.");
        } finally {
            old.close();
        }
    }

    final void save() {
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
        List<Ban> gone = book.expired(now);
        gone.forEach(this::ended);
        if (gone.isEmpty() && swept) {
            return;
        }
        swept = true;
        BanTable t = table();
        for (Ban b : t.due(now)) {
            if (t.expire(b, EXPIRED) && now - b.until < NEWS) {
                b.removedBy = Ban.SELF;
                b.removedReason = EXPIRED;
                b.removedAt = b.until;
                lapsed(b);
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
                gone(b, "Yasak kaldırıldı");
            }
        }
        for (long id : ids) {
            Ban b = t.get(id);
            long now = System.currentTimeMillis();
            if (b != null && b.active(now) && !waiting(id) && (b.address() ? book.address(b.ip, now) : book.player(b.uuid, b.name, now)) == null) {
                book.add(b);
                arrived(b);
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
            plugin.getLogger().warning(word + " veritabanına ulaşılamadı, yeniden denenecek (kayıtlar bellekte geçerli): " + e);
        }
    }

    final void submit(Runnable r) {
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

    /** Eskisinin yerine gecer. @param saved veritabanina yazilinca, yasak is parcaciginda; null olabilir */
    void add(Ban b, Runnable saved) {
        long now = System.currentTimeMillis();
        Ban old = b.address() ? book.address(b.ip, now) : book.player(b.known() ? b.uuid : null, b.name, now);
        if (old != null) {
            end(old, b.by, "Yerine yenisi verildi");
            gone(old, "Yerine yeni yasak verildi");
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
}
