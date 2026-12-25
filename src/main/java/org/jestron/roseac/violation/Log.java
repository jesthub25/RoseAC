package org.jestron.roseac.violation;

import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.server.Duty;
import org.jestron.roseac.server.Vpn;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Kayitlar: gunluk dosya ve SQLite/MySQL. Butun disk isi tek arka plan is parcaciginda yapilir. */
public final class Log {

    /** Gecmis satiri. */
    public static final class Row {
        public long time;
        public String check;
        public double vl;
        public String detail;
        public String player;
        public String uuid;
        public int ping;
        public double tps;
        public String world;
        public int x;
        public int y;
        public int z;
    }

    /** Tek hilenin toplami. */
    public static final class Group {
        public String check;
        public int count;
        public double worst;
        public long last;
    }

    /** Bir gecmis sayfasi. */
    public static final class Page {
        public final List<Row> rows = new ArrayList<>();
        public int page;
        public int pages;
        public int total;
    }

    /** Sicil satiri: ceza, uyari ya da not. */
    public static final class Mark {
        public long time;
        public String kind;
        /** Yetkili ya da yakalayan kontrol. */
        public String by;
        public String reason;
        public String detail;
        public String player;
        public String uuid;
    }

    /** Gunluk ozet. */
    public static final class Summary {
        public int violations;
        public int players;
        public int punishments;
        /** Ad -> isaret sayisi, coktan aza. */
        public final Map<String, Integer> topPlayers = new LinkedHashMap<>();
        public final Map<String, Integer> topChecks = new LinkedHashMap<>();
        public final Map<String, Integer> kinds = new LinkedHashMap<>();
    }

    /** /roseac kayit icin ozet. */
    public static final class Stats {
        public int violations;
        public int punishments;
        /** Bayt; bilinmiyorsa negatif. */
        public long size = -1;
        /** Siradaki ihlalin silinecegi an; yoksa 0. */
        public long next;
    }

    /** Silme turlari arasi en az sure: arka arkaya dolan kayitlar birlikte silinir. */
    private static final long SPACING = 10_000L;
    private static final long HOUR = 3_600_000L;
    /** Veritabanina ulasilamazken bellekte en cok bu kadar kayit bekler. */
    private static final int KEEP = 5000;

    private final RoseAC plugin;
    private final Settings settings;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "RoseAC-kayit");
        t.setDaemon(true);
        return t;
    });
    private final Store store;
    private final File folder;
    private volatile boolean usable;
    /** Ayarlarda veritabani secili; ulasilamiyor olabilir. */
    private final boolean wanted;
    private final List<Violations.Record> batch = new ArrayList<>();
    private boolean scheduled;
    /** Veritabanina yazilamamis ihlaller; yalniz kayit is parcaciginda. */
    private final List<Violations.Record> unsaved = new ArrayList<>();
    /** Yazilamamis ceza kayitlari: sicil eksik kalmasin. */
    private final List<Object[]> owed = new ArrayList<>();
    private long lastError;
    private long nextFiles;
    private volatile ScheduledFuture<?> purge;
    private volatile ScheduledFuture<?> retry;
    private volatile boolean closing;
    /** Raporlar kayit veritabani kapaliyken de kalici olsun: o zaman kendi dosyasinda durur. */
    private Store own;

    /** Rapor tablosunda bir is. */
    public interface Query<T> {
        T run(ReportTable t) throws SQLException;
    }

    public Log(RoseAC plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.folder = new File(plugin.getDataFolder(), "kayitlar");
        boolean mysql = settings.database.equals("mysql");
        this.wanted = this.usable = mysql || settings.database.equals("sqlite");
        this.store = mysql ? Store.mysql(settings.mysqlHost, settings.mysqlPort, settings.mysqlDatabase, settings.mysqlUser, settings.mysqlPassword,
                settings.keepViolations, settings.keepPunishments)
                : Store.sqlite(new File(plugin.getDataFolder(), "kayitlar.db"), settings.keepViolations, settings.keepPunishments);
        worker.execute(this::open);
    }

    public boolean database() {
        return usable;
    }

    private void open() {
        if (usable) {
            try {
                store.connect();
            } catch (SQLException | ClassNotFoundException | IOException e) {
                usable = false;
                plugin.getLogger().warning("Veritabanı açılamadı, dakikada bir yeniden denenecek; o zamana kadar yalnızca dosyaya yazılacak: " + e.getMessage());
                retry();
            }
        }
        // Sunucu kapaliyken suresi dolanlar hemen silinir
        purge();
    }

    /** Sunucudan sonra acilan MySQL: kayitlar yeniden baslatmadan devam etsin. */
    private void retry() {
        if (closing) {
            return;
        }
        try {
            retry = worker.schedule(() -> {
                try {
                    store.connect();
                    usable = true;
                    plugin.getLogger().info("Veritabanına bağlanıldı, kayıtlar oraya yazılıyor.");
                    flush();
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    retry();
                }
            }, 60, TimeUnit.SECONDS);
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
        if (closing && retry != null) {
            retry.cancel(false);
        }
    }

    // ------------------------------------------------------------------ raporlar

    private Store reportStore() {
        if (usable) {
            return store;
        }
        if (own == null) {
            own = Store.sqlite(new File(plugin.getDataFolder(), "raporlar.db"), 0, 0);
        }
        return own;
    }

    /** Is ve sonucu kayit is parcaciginda calisir; veritabanina ulasilamazsa sonuc null olur. */
    public <T> void reports(Query<T> q, Consumer<T> result) {
        submit(() -> {
            T out = null;
            try {
                out = q.run(new ReportTable(reportStore().connect()));
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(out);
        });
    }

    /** Oyuncunun raporlari silindikten sonra dosyadaki yeri de bosaltilir. */
    public void compactReports(int deleted) {
        submit(() -> {
            try {
                Store s = reportStore();
                s.connect();
                s.compact(deleted, System.currentTimeMillis());
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
        });
    }

    // ------------------------------------------------------------------ omur

    /**
     * Suresi dolan kayitlari siler ve siradaki kaydin dolacagi ana kurulur: bosuna sorgu atilmaz, kayit en gec
     * {@link #SPACING} gecikmeyle gider.
     */
    private void purge() {
        long now = System.currentTimeMillis(), keep = settings.keepViolations;
        long wait = HOUR;
        if (settings.keepReports > 0) {
            reports(t -> t.purge(now - settings.keepReports), n -> {
                if (n != null && n > 0) {
                    compactReports(n);
                }
            });
        }
        if (usable && (keep > 0 || settings.keepPunishments > 0)) {
            try {
                store.purge(now);
                wait = Math.min(wait, store.nextExpiry() - now);
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
                wait = 60_000L;
            }
        }
        if (keep > 0) {
            wait = Math.min(wait, keep);
            if (settings.fileLog) {
                // Dosya satir satir yeniden yazildigi icin daha seyrek
                if (now >= nextFiles) {
                    nextFiles = now + Math.min(300_000L, Math.max(SPACING, keep / 20));
                    try {
                        Store.pruneFiles(folder, now - keep);
                    } catch (IOException | RuntimeException e) {
                        plugin.getLogger().warning("Eski günlük temizlenemedi: " + e.getMessage());
                    }
                }
                wait = Math.min(wait, nextFiles - now);
            }
        }
        if (closing) {
            return;
        }
        try {
            purge = worker.schedule(this::purge, Math.max(SPACING, wait), TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ignored) {
            // Kapaniyor
        }
        if (closing && purge != null) {
            purge.cancel(false);
        }
    }

    /** Kaydin silinecegi an; suresizse 0. */
    public long expiry(long time) {
        return settings.keepViolations > 0 ? time + settings.keepViolations : 0;
    }

    /** Sonuc arka plan is parcaciginda gelir; okunamazsa null. */
    public void stats(Consumer<Stats> result) {
        submit(() -> {
            flush();
            Stats out = null;
            try {
                out = store.stats();
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(out);
        });
    }

    /** Son sureye ait ozet; veritabani kapaliysa ya da okunamazsa null. Sonuc arka plan is parcaciginda gelir. */
    public void summary(long span, Consumer<Summary> result) {
        submit(() -> {
            flush();
            Summary out = null;
            if (usable) {
                try {
                    out = store.summary(System.currentTimeMillis() - span);
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    // ------------------------------------------------------------------ yazma

    void violation(Violations.Record r) {
        synchronized (batch) {
            if (batch.size() < KEEP) {
                batch.add(r);
            }
            if (scheduled) {
                return;
            }
            scheduled = true;
        }
        submit(() -> {
            try {
                // Kisa sure bekleyip toplu yazmak, saldiri aninda diski yormaz.
                TimeUnit.MILLISECONDS.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            flush();
        });
    }

    /** Kucuk disk isleri ayni arka plan is parcaciginda. */
    public void background(Runnable r) {
        submit(r);
    }

    private void submit(Runnable r) {
        if (!worker.isShutdown()) {
            worker.execute(r);
        }
    }

    private void flush() {
        List<Violations.Record> list;
        synchronized (batch) {
            list = new ArrayList<>(batch);
            batch.clear();
            scheduled = false;
        }
        if (!list.isEmpty()) {
            text(list);
            if (wanted) {
                unsaved.addAll(list);
            }
        }
        if (unsaved.size() > KEEP) {
            unsaved.subList(0, unsaved.size() - KEEP).clear();
        }
        if (!usable) {
            return;
        }
        if (!unsaved.isEmpty() && insert(unsaved)) {
            unsaved.clear();
        }
        while (!owed.isEmpty() && insert(owed.get(0))) {
            owed.remove(0);
        }
    }

    private void text(List<Violations.Record> list) {
        // Gece yarisi yazilan son saniyelerin satirlari kendi gunlerinin dosyasina gider
        Map<String, List<String>> days = new LinkedHashMap<>();
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
        for (Violations.Record r : list) {
            days.computeIfAbsent(Store.day(r.time), k -> new ArrayList<>()).add(String.format(Locale.ROOT, "[%s] %s | %s | VL %.1f/%.0f | %s | ping=%d tps=%.1f | %s %d %d %d", f.format(new Date(r.time)),
                    r.player, r.check, r.vl, r.limit, r.detail, r.ping, r.tps, r.world, r.x, r.y, r.z));
        }
        for (Map.Entry<String, List<String>> e : days.entrySet()) {
            write(e.getKey(), e.getValue());
        }
    }

    /** Kaydin kendisi bozuk: yeniden denemek ise yaramaz, arkasindakileri de bekletirdi. */
    private static boolean hopeless(Exception e) {
        String state = e instanceof SQLException ? ((SQLException) e).getSQLState() : null;
        return state != null && (state.startsWith("22") || state.startsWith("23") || state.startsWith("42"));
    }

    /** @return isi bitti mi; ulasilamadiysa sonra yeniden denenir */
    private boolean insert(List<Violations.Record> list) {
        boolean done = false;
        Connection connection = null;
        try {
            connection = store.connect();
            connection.setAutoCommit(false);
            try (PreparedStatement s = connection.prepareStatement("INSERT INTO roseac_ihlal (zaman, uuid, oyuncu, kontrol, vl, detay, ping, tps, dunya, x, y, z) "
                    + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)")) {
                for (Violations.Record r : list) {
                    s.setLong(1, r.time);
                    s.setString(2, r.uuid);
                    s.setString(3, r.player);
                    s.setString(4, r.check);
                    s.setDouble(5, r.vl);
                    s.setString(6, cut(r.detail));
                    s.setInt(7, r.ping);
                    s.setDouble(8, r.tps);
                    s.setString(9, r.world);
                    s.setInt(10, r.x);
                    s.setInt(11, r.y);
                    s.setInt(12, r.z);
                    s.addBatch();
                }
                s.executeBatch();
            }
            connection.commit();
            done = true;
        } catch (SQLException | ClassNotFoundException | IOException e) {
            error(e);
            done = hopeless(e);
        }
        try {
            if (connection != null && !connection.isClosed()) {
                // Hata olduysa yarim islem geri alinir; yoksa sonraki kayitlar hic islenmezdi
                if (!connection.getAutoCommit()) {
                    connection.rollback();
                }
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            error(e);
        }
        return done;
    }

    private void error(Exception e) {
        long now = System.currentTimeMillis();
        if (now - lastError > 60_000) {
            lastError = now;
            plugin.getLogger().warning("Kayıt yazılamadı: " + e.getMessage());
        }
    }

    private static String cut(String s) {
        return s.length() > 255 ? s.substring(0, 255) : s;
    }

    private void write(String day, List<String> lines) {
        if (!settings.fileLog) {
            return;
        }
        Path p = new File(folder, day + ".log").toPath();
        try {
            Files.createDirectories(p.getParent());
            try (BufferedWriter w = Files.newBufferedWriter(p, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                for (String l : lines) {
                    w.write(l);
                    w.newLine();
                }
            }
        } catch (IOException e) {
            error(e);
        }
    }

    /** Hile kontrolunun sonucunu sicile isler. @param how temiz, hile, gelmeme, itiraf, kacma ya da baska */
    public void control(String player, String uuid, String by, String how, String result) {
        punishment(new Violations.Record(player, uuid, by, how), "kontrol", result);
    }

    /** Kapatilan raporlar yetkilinin karnesine; oyuncunun sicilinde gorunmez. */
    public void report(String player, String uuid, String by, String result) {
        punishment(new Violations.Record(player, uuid, by, ""), "rapor", result);
    }

    /** Savastan kacma; yetkili karnesine girmez. @param foe rakibi */
    public void fled(String player, String uuid, String foe, String what, String where) {
        punishment(new Violations.Record(player, uuid, foe, where), "savas", what);
    }

    /** Verilen andan beri kac kez savastan kacti; bu kez de sayilir. */
    public void flights(String uuid, long since, IntConsumer result) {
        punishments(uuid, "savas", since, result);
    }

    /** Oyuncunun onceki hile kontrolleri. */
    public static final class Past {
        public int controls;
        public int confessions;
        /** Son kontrol; hic yoksa 0 ve bos. */
        public long time;
        public String result = "";
    }

    /** Veritabani kapaliysa ya da okunamazsa bos kayit gelir. */
    public void past(String uuid, Consumer<Past> result) {
        submit(() -> {
            Past out = new Past();
            if (usable) {
                try (PreparedStatement s = store.connect().prepareStatement("SELECT zaman, sebep, detay FROM roseac_ceza WHERE uuid=? AND tur='kontrol' ORDER BY zaman DESC, id DESC")) {
                    s.setString(1, uuid);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            if (out.controls++ == 0) {
                                out.time = rs.getLong(1);
                                out.result = rs.getString(2);
                            }
                            out.confessions += "itiraf".equals(rs.getString(3)) ? 1 : 0;
                        }
                    }
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    /** Yetkili -> {kontrol, temiz cikan}; cok kontrol yapandan aza. */
    public void controllers(long since, Consumer<Map<String, int[]>> result) {
        submit(() -> {
            Map<String, int[]> out = new LinkedHashMap<>();
            if (usable) {
                try (PreparedStatement s = store.connect().prepareStatement("SELECT kontrol, COUNT(*) AS adet, SUM(CASE WHEN detay IN ('temiz', '') THEN 1 ELSE 0 END) "
                        + "FROM roseac_ceza WHERE tur='kontrol' AND zaman>? GROUP BY kontrol ORDER BY adet DESC LIMIT 20")) {
                    s.setLong(1, since);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            out.put(rs.getString(1), new int[]{rs.getInt(2), rs.getInt(3)});
                        }
                    }
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    void punishment(Violations.Record r, String kind, String reason) {
        submit(() -> {
            flush();
            List<String> lines = new ArrayList<>();
            lines.add(String.format(Locale.ROOT, "[%s] >>> CEZA %s | %s | %s | VL %.1f | %s", new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(r.time)),
                    r.player, kind, r.check, r.vl, r.detail));
            write(Store.day(r.time), lines);
            if (!wanted) {
                return;
            }
            Object[] row = {r.time, r.uuid, r.player, r.check, kind, cut(reason), cut(r.detail)};
            if ((!usable || !owed.isEmpty() || !insert(row)) && owed.size() < KEEP) {
                owed.add(row);
            }
        });
    }

    /** @return isi bitti mi */
    private boolean insert(Object[] row) {
        try (PreparedStatement s = store.connect().prepareStatement("INSERT INTO roseac_ceza (zaman, uuid, oyuncu, kontrol, tur, sebep, detay) VALUES (?,?,?,?,?,?,?)")) {
            for (int i = 0; i < row.length; i++) {
                s.setObject(i + 1, row[i]);
            }
            s.executeUpdate();
            return true;
        } catch (SQLException | ClassNotFoundException | IOException e) {
            error(e);
            return hopeless(e);
        }
    }

    // ------------------------------------------------------------------ yetkili karnesi

    /** Yetkilinin yaptiklari. */
    public static final class Card {
        public final String name;
        /** Oyun suresi tutulduysa bilinir; yoksa null. */
        public String uuid;
        public int bans;
        public int mutes;
        public int warnings;
        public int kicks;
        public int controls;
        public int reports;
        public int notes;
        /** Kaldirdigi ban ve susturma. */
        public int lifted;
        public int minutes;
        public int active;
        public int hidden;
        /** Son islemi; yoksa 0. */
        public long last;

        Card(String name) {
            this.name = name;
        }

        public int total() {
            return bans + mutes + warnings + kicks + controls + reports;
        }
    }

    /** Oyun dakikalarini gunlerine ekler. */
    public void duty(List<Duty.Shift> all) {
        String day = Store.day(System.currentTimeMillis());
        submit(() -> {
            if (!usable) {
                return;
            }
            try {
                store.duty(day, all);
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
        });
    }

    /** Sicile yetkili notu; duyurulmaz. */
    public void remark(String player, String uuid, String by, String text) {
        punishment(new Violations.Record(player, uuid, by, ""), "not", text);
    }

    /** VPN engelinin hatirladigi adresler; veritabani yoksa hic cagrilmaz. */
    public void addresses(long since, Consumer<List<Vpn.Verdict>> result) {
        submit(() -> {
            if (usable) {
                try {
                    result.accept(store.addresses(since));
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
        });
    }

    public void address(Vpn.Verdict v) {
        submit(() -> {
            if (usable) {
                try {
                    store.address(v);
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
        });
    }

    public void forgetAddresses() {
        submit(() -> {
            if (usable) {
                try {
                    store.forgetAddresses();
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
        });
    }

    /** Butun yetkililer, cok is yapandan aza; okunamazsa null. Sonuc arka plan is parcaciginda gelir. @param since 0 = hepsi */
    public void cards(long since, Consumer<List<Card>> result) {
        submit(() -> {
            List<Card> out = null;
            if (usable) {
                try {
                    out = store.cards(since);
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    /** Yetkilinin tek islemi. */
    public static final class Deed {
        public long time;
        public String kind;
        public String player;
        public String reason;
        public String detail;
    }

    /** Yetkilinin son islemleri, yeniden eskiye; okunamazsa bos. */
    public void deeds(String by, int limit, Consumer<List<Deed>> result) {
        submit(() -> {
            List<Deed> out = new ArrayList<>();
            if (usable) {
                try {
                    out = store.deeds(by, limit);
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    /** Oyuncunun ayni sebepten kac cezasi var: sebep -> adet. Okunamazsa bos. */
    public void causes(String player, String uuid, long since, Consumer<Map<String, Integer>> result) {
        submit(() -> {
            Map<String, Integer> out = new HashMap<>();
            if (usable) {
                try {
                    out = store.causes(player, uuid, since);
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    // ------------------------------------------------------------------ okuma (sonuc arka plan is parcaciginda gelir)

    void punishments(String uuid, String kind, long since, IntConsumer result) {
        submit(() -> {
            int n = 0;
            try {
                try (PreparedStatement s = store.connect().prepareStatement("SELECT COUNT(*) FROM roseac_ceza WHERE uuid=? AND tur=? AND zaman>?")) {
                    s.setString(1, uuid);
                    s.setString(2, kind);
                    s.setLong(3, since);
                    try (ResultSet rs = s.executeQuery()) {
                        n = rs.next() ? rs.getInt(1) : 0;
                    }
                }
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(n);
        });
    }

    /** Oyuncunun sicili, yeniden eskiye; okunamazsa bos liste. */
    public void marks(String player, int limit, Consumer<List<Mark>> result) {
        submit(() -> {
            List<Mark> out = new ArrayList<>();
            if (usable) {
                try (PreparedStatement s = store.connect().prepareStatement("SELECT zaman, tur, kontrol, sebep, detay, oyuncu, uuid FROM roseac_ceza WHERE " + store.same("oyuncu") + " AND tur<>'rapor' ORDER BY zaman DESC, id DESC LIMIT ?")) {
                    s.setString(1, player);
                    s.setInt(2, limit);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            Mark m = new Mark();
                            m.time = rs.getLong(1);
                            m.kind = rs.getString(2);
                            m.by = rs.getString(3);
                            m.reason = rs.getString(4);
                            m.detail = rs.getString(5);
                            m.player = rs.getString(6);
                            m.uuid = rs.getString(7);
                            out.add(m);
                        }
                    }
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    /** Hile basina toplamlar, coktan aza; okunamazsa bos. */
    public void groups(String player, Consumer<List<Group>> result) {
        submit(() -> {
            flush();
            List<Group> out = new ArrayList<>();
            if (usable) {
                try (PreparedStatement s = store.connect().prepareStatement("SELECT kontrol, COUNT(*) AS adet, MAX(vl), MAX(zaman) FROM roseac_ihlal WHERE " + store.same("oyuncu") + " AND zaman>? GROUP BY kontrol ORDER BY adet DESC, kontrol")) {
                    s.setString(1, player);
                    s.setLong(2, store.cutoff(System.currentTimeMillis()));
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            Group g = new Group();
                            g.check = rs.getString(1);
                            g.count = rs.getInt(2);
                            g.worst = rs.getDouble(3);
                            g.last = rs.getLong(4);
                            out.add(g);
                        }
                    }
                } catch (SQLException | ClassNotFoundException | IOException e) {
                    error(e);
                }
            }
            result.accept(out);
        });
    }

    public void history(String player, int page, int size, Consumer<Page> result) {
        history(player, null, page, size, result);
    }

    /** @param check yalniz bu kontrol; hepsi icin null */
    public void history(String player, String check, int page, int size, Consumer<Page> result) {
        String where = " FROM roseac_ihlal WHERE " + store.same("oyuncu") + " AND zaman>?" + (check == null ? "" : " AND kontrol=?");
        int next = check == null ? 3 : 4;
        submit(() -> {
            flush();
            Page out = new Page();
            out.page = 1;
            out.pages = 1;
            if (!usable) {
                result.accept(out);
                return;
            }
            try {
                Connection connection = store.connect();
                long cutoff = store.cutoff(System.currentTimeMillis());
                int total = 0;
                try (PreparedStatement s = connection.prepareStatement("SELECT COUNT(*)" + where)) {
                    s.setString(1, player);
                    s.setLong(2, cutoff);
                    if (check != null) {
                        s.setString(3, check);
                    }
                    try (ResultSet rs = s.executeQuery()) {
                        total = rs.next() ? rs.getInt(1) : 0;
                    }
                }
                out.total = total;
                out.pages = Math.max(1, (total + size - 1) / size);
                out.page = Math.max(1, Math.min(page, out.pages));
                try (PreparedStatement s = connection.prepareStatement("SELECT zaman, kontrol, vl, detay, oyuncu, uuid, ping, tps, dunya, x, y, z" + where + " ORDER BY zaman DESC, id DESC LIMIT ? OFFSET ?")) {
                    s.setString(1, player);
                    s.setLong(2, cutoff);
                    if (check != null) {
                        s.setString(3, check);
                    }
                    s.setInt(next, size);
                    s.setInt(next + 1, (out.page - 1) * size);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            Row r = new Row();
                            r.time = rs.getLong(1);
                            r.check = rs.getString(2);
                            r.vl = rs.getDouble(3);
                            r.detail = rs.getString(4);
                            r.player = rs.getString(5);
                            r.uuid = rs.getString(6);
                            r.ping = rs.getInt(7);
                            r.tps = rs.getDouble(8);
                            r.world = rs.getString(9);
                            r.x = rs.getInt(10);
                            r.y = rs.getInt(11);
                            r.z = rs.getInt(12);
                            out.rows.add(r);
                        }
                    }
                }
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
            result.accept(out);
        });
    }

    public void close() {
        closing = true;
        ScheduledFuture<?> p = purge;
        if (p != null) {
            p.cancel(false);
        }
        p = retry;
        if (p != null) {
            p.cancel(false);
        }
        worker.execute(() -> {
            flush();
            store.close();
            if (own != null) {
                own.close();
            }
        });
        worker.shutdown();
        try {
            if (!worker.awaitTermination(8, TimeUnit.SECONDS)) {
                worker.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
