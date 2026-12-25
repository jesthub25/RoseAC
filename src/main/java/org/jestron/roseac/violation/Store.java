package org.jestron.roseac.violation;

import org.jestron.roseac.server.Duty;
import org.jestron.roseac.server.Vpn;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * SQLite/MySQL tablolari ve kayitlarin omru. Her kayit kendi zamanindan itibaren ayarlanan sure kadar yasar, sonra kalici
 * silinir; SQLite dosyasinda bosalan yer de diske geri verilir. Tek is parcacigindan kullanilir.
 */
final class Store {

    static final String VIOLATIONS = "roseac_ihlal";
    static final String PUNISHMENTS = "roseac_ceza";
    /** Yetkililerin gunluk oyun suresi. */
    static final String DUTY = "roseac_mesai";
    static final String ADDRESSES = "roseac_adres";

    private final String url;
    private final Properties login;
    private final boolean mysql;
    private final File file;
    /** Kaydin omru (ms); 0 = silinmez. */
    final long keepViolations;
    final long keepPunishments;
    /** Yalnizca yasak ya da susturma tablosu: kayitlardan ayri dosyada durur, kayit silmek banlari kaldirmaz. Kayit deposunda null. */
    private final String ledger;
    private Connection connection;
    /** Son sikistirmadan beri silinen satir (MySQL). */
    private int removed;
    private long lastOptimize = System.currentTimeMillis();

    private Store(String url, Properties login, boolean mysql, File file, long keepViolations, long keepPunishments, String ledger) {
        this.url = url;
        this.login = login;
        this.mysql = mysql;
        this.file = file;
        this.keepViolations = keepViolations;
        this.keepPunishments = keepPunishments;
        this.ledger = ledger;
    }

    static Store sqlite(File file, long keepViolations, long keepPunishments) {
        return new Store("jdbc:sqlite:" + file.getAbsolutePath(), new Properties(), false, file, keepViolations, keepPunishments, null);
    }

    static Store mysql(String host, int port, String database, String user, String password, long keepViolations, long keepPunishments) {
        Properties p = new Properties();
        p.setProperty("user", user);
        p.setProperty("password", password);
        p.setProperty("useSSL", "false");
        p.setProperty("allowPublicKeyRetrieval", "true");
        p.setProperty("useUnicode", "true");
        p.setProperty("characterEncoding", "utf8");
        p.setProperty("connectTimeout", "8000");
        return new Store("jdbc:mysql://" + host + ":" + port + "/" + database, p, true, null, keepViolations, keepPunishments, null);
    }

    /** Yalnizca yasaklarin dosyasi. */
    static Store bans(File file) {
        return ledger(file, BanTable.NAME);
    }

    static Store ledger(File file, String table) {
        return new Store("jdbc:sqlite:" + file.getAbsolutePath(), new Properties(), false, file, 0, 0, table);
    }

    /** Ayni MySQL'e ayri baglanan, yalnizca verilen tabloyu tutan depo. */
    Store ledger(String table) {
        return new Store(url, login, true, null, 0, 0, table);
    }

    boolean shared() {
        return mysql;
    }

    Connection connect() throws SQLException, ClassNotFoundException, IOException {
        if (connection != null && !connection.isClosed() && (!mysql || connection.isValid(2))) {
            return connection;
        }
        if (mysql) {
            try {
                Class.forName("com.mysql.cj.jdbc.Driver");
            } catch (ClassNotFoundException e) {
                Class.forName("com.mysql.jdbc.Driver");
            }
        } else {
            Class.forName("org.sqlite.JDBC");
            Files.createDirectories(file.getAbsoluteFile().getParentFile().toPath());
        }
        connection = DriverManager.getConnection(url, login);
        String id = mysql ? "BIGINT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        String end = mysql ? ") DEFAULT CHARSET=utf8mb4" : ")";
        try (Statement s = connection.createStatement()) {
            if (!mysql) {
                shrinkable(s);
                s.execute("PRAGMA journal_mode=WAL");
                // Yasak guc kesintisinde de kaybolmasin
                s.execute("PRAGMA synchronous=" + (ledger != null ? "FULL" : "NORMAL"));
                // Silinen satirin icerigi sifirlanir, dosyadan geri getirilemez
                s.execute("PRAGMA secure_delete=ON");
            }
            if (ledger != null) {
                s.execute("CREATE TABLE IF NOT EXISTS " + ledger + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), ad VARCHAR(32), ip VARCHAR(45), "
                        + "sebep VARCHAR(255), yetkili VARCHAR(32), kaynak VARCHAR(48), bitis BIGINT, kaldiran VARCHAR(32), kaldirma_zamani BIGINT, kaldirma_sebebi VARCHAR(255)"
                        + (ledger.equals(BanTable.MUTES) ? ", ileti VARCHAR(255)" : "") + end);
                index(s, ledger + "_ad", ledger + "(ad)");
                index(s, ledger + "_uuid", ledger + "(uuid)");
                return connection;
            }
            s.execute("CREATE TABLE IF NOT EXISTS " + VIOLATIONS + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "vl DOUBLE, detay VARCHAR(255), ping INT, tps DOUBLE, dunya VARCHAR(64), x INT, y INT, z INT" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + PUNISHMENTS + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "tur VARCHAR(32), sebep VARCHAR(255), detay VARCHAR(255)" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + ReportTable.NAME + " (id " + id + ", zaman BIGINT, hedef_uuid VARCHAR(36), hedef VARCHAR(32), uuid VARCHAR(36), "
                    + "oyuncu VARCHAR(32), sebep VARCHAR(255), yer VARCHAR(128), olcum VARCHAR(128)" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + DUTY + " (gun VARCHAR(10), uuid VARCHAR(36), oyuncu VARCHAR(32), dakika INT, aktif INT, gizli INT, PRIMARY KEY (gun, uuid)" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + ADDRESSES + " (ip VARCHAR(45) PRIMARY KEY, zaman BIGINT, tur VARCHAR(16), saglayici VARCHAR(128), ulke VARCHAR(8), risk INT" + end);
            // SQLite'ta ad dizini buyuk kucuk harf ayirmazsa kullanilabilir; MySQL'in kendi siralamasi zaten ayirmaz
            String any = mysql ? "" : " COLLATE NOCASE";
            index(s, mysql ? "roseac_ihlal_oyuncu" : "roseac_ihlal_ad", VIOLATIONS + "(oyuncu" + any + ", zaman)");
            if (!mysql) {
                s.execute("DROP INDEX IF EXISTS roseac_ihlal_oyuncu");
            }
            index(s, "roseac_ceza_ad", PUNISHMENTS + "(oyuncu" + any + ", zaman)");
            index(s, "roseac_ceza_yetkili", PUNISHMENTS + "(kontrol" + any + ", zaman)");
            index(s, "roseac_ceza_uuid", PUNISHMENTS + "(uuid, zaman)");
            index(s, "roseac_ihlal_zaman", VIOLATIONS + "(zaman)");
            index(s, "roseac_ceza_zaman", PUNISHMENTS + "(zaman)");
            index(s, "roseac_rapor_hedef", ReportTable.NAME + "(hedef_uuid, zaman)");
        }
        return connection;
    }

    /** SQLite dosyasi yalnizca bu kipte kuculebilir; eski dosyalar bir kez yeniden yazilir. */
    private static void shrinkable(Statement s) {
        try {
            if (number(s, "PRAGMA auto_vacuum") == 2) {
                return;
            }
            boolean old = number(s, "SELECT COUNT(*) FROM sqlite_master") > 0;
            s.executeUpdate("PRAGMA auto_vacuum=INCREMENTAL");
            if (old) {
                s.executeUpdate("VACUUM");
            }
        } catch (SQLException ignored) {
            // Dosya baska bir islemce mesgul: kayit yine calisir, bir sonraki acilista yeniden denenir
        }
    }

    private static long number(Statement s, String sql) throws SQLException {
        try (ResultSet r = s.executeQuery(sql)) {
            return r.next() ? r.getLong(1) : 0;
        }
    }

    private void index(Statement s, String name, String on) throws SQLException {
        try {
            s.execute("CREATE INDEX " + (mysql ? "" : "IF NOT EXISTS ") + name + " ON " + on);
        } catch (SQLException e) {
            // MySQL: 1061 = dizin zaten var
            if (e.getErrorCode() != 1061) {
                throw e;
            }
        }
    }

    /** Buyuk kucuk harf ayirmadan esitlik; dizini kullanir. */
    String same(String column) {
        return mysql ? column + "=?" : column + " COLLATE NOCASE=?";
    }

    // ------------------------------------------------------------------ omur

    /** Bu andan eski (ya da tam bu andaki) ihlaller artik yok sayilir. */
    long cutoff(long now) {
        return keepViolations > 0 ? now - keepViolations : Long.MIN_VALUE;
    }

    /** Suresi dolanlari siler ve yerlerini bosaltir. @return silinen satir sayisi */
    int purge(long now) throws SQLException, ClassNotFoundException, IOException {
        connect();
        int n = delete(VIOLATIONS, keepViolations, now) + delete(PUNISHMENTS, keepPunishments, now);
        if (n > 0) {
            compact(n, now);
        }
        return n;
    }

    private int delete(String table, long keep, long now) throws SQLException {
        if (keep <= 0) {
            return 0;
        }
        try (PreparedStatement s = connection.prepareStatement("DELETE FROM " + table + " WHERE zaman <= ?")) {
            s.setLong(1, now - keep);
            return s.executeUpdate();
        }
    }

    /** Silinen satirlarin yerini bosaltir. */
    void compact(int n, long now) throws SQLException {
        try (Statement s = connection.createStatement()) {
            if (!mysql) {
                s.executeUpdate("PRAGMA incremental_vacuum");
                try (ResultSet r = s.executeQuery("PRAGMA wal_checkpoint(TRUNCATE)")) {
                    r.next();
                }
                return;
            }
            // InnoDB bosalan yeri yeni kayitlar icin kendisi kullanir; cok silinince gunde bir kez diske geri verilir.
            removed += n;
            if (removed > 5000 && now - lastOptimize > 86_400_000L) {
                removed = 0;
                lastOptimize = now;
                for (String t : new String[]{VIOLATIONS, PUNISHMENTS, ReportTable.NAME}) {
                    try (ResultSet r = s.executeQuery("OPTIMIZE TABLE " + t)) {
                        r.next();
                    }
                }
            }
        }
    }

    /** Siradaki kaydin silinecegi an; silinecek kayit yoksa Long.MAX_VALUE. */
    long nextExpiry() throws SQLException, ClassNotFoundException, IOException {
        connect();
        return Math.min(oldest(VIOLATIONS, keepViolations), oldest(PUNISHMENTS, keepPunishments));
    }

    private long oldest(String table, long keep) throws SQLException {
        if (keep <= 0) {
            return Long.MAX_VALUE;
        }
        try (Statement s = connection.createStatement(); ResultSet r = s.executeQuery("SELECT MIN(zaman) FROM " + table)) {
            long t = r.next() ? r.getLong(1) : 0;
            return t == 0 ? Long.MAX_VALUE : t + keep;
        }
    }

    Log.Stats stats() throws SQLException, ClassNotFoundException, IOException {
        connect();
        Log.Stats o = new Log.Stats();
        try (Statement s = connection.createStatement()) {
            o.violations = (int) number(s, "SELECT COUNT(*) FROM " + VIOLATIONS);
            o.punishments = (int) number(s, "SELECT COUNT(*) FROM " + PUNISHMENTS);
            if (mysql) {
                o.size = number(s, "SELECT SUM(data_length + index_length) FROM information_schema.tables WHERE table_schema = DATABASE() "
                        + "AND table_name IN ('" + VIOLATIONS + "', '" + PUNISHMENTS + "', '" + ReportTable.NAME + "')");
            } else {
                o.size = file.length() + new File(file.getPath() + "-wal").length();
            }
        }
        long next = oldest(VIOLATIONS, keepViolations);
        o.next = next == Long.MAX_VALUE ? 0 : next;
        return o;
    }

    Log.Summary summary(long since) throws SQLException, ClassNotFoundException, IOException {
        connect();
        Log.Summary o = new Log.Summary();
        long from = Math.max(since, cutoff(System.currentTimeMillis()));
        try (Statement s = connection.createStatement()) {
            o.violations = (int) number(s, "SELECT COUNT(*) FROM " + VIOLATIONS + " WHERE zaman>" + from);
            o.players = (int) number(s, "SELECT COUNT(DISTINCT uuid) FROM " + VIOLATIONS + " WHERE zaman>" + from);
            o.punishments = (int) number(s, "SELECT COUNT(*) FROM " + PUNISHMENTS + " WHERE tur NOT IN ('not', 'kontrol', 'af', 'unmute', 'rapor', 'savas') AND zaman>" + since);
            top(s, o.topPlayers, "oyuncu", VIOLATIONS + " WHERE zaman>" + from);
            top(s, o.topChecks, "kontrol", VIOLATIONS + " WHERE zaman>" + from);
            top(s, o.kinds, "tur", PUNISHMENTS + " WHERE tur NOT IN ('not', 'kontrol', 'af', 'unmute', 'rapor', 'savas') AND zaman>" + since);
        }
        return o;
    }

    private static void top(Statement s, Map<String, Integer> to, String column, String from) throws SQLException {
        try (ResultSet r = s.executeQuery("SELECT " + column + ", COUNT(*) AS adet FROM " + from + " GROUP BY " + column + " ORDER BY adet DESC LIMIT 5")) {
            while (r.next()) {
                to.put(r.getString(1), r.getInt(2));
            }
        }
    }

    // ------------------------------------------------------------------ yetkililer

    void duty(String day, List<Duty.Shift> all) throws SQLException, ClassNotFoundException, IOException {
        connect();
        for (Duty.Shift t : all) {
            // Iki surucude de ayni yazim: once ekle, satir yoksa ac
            try (PreparedStatement s = connection.prepareStatement("UPDATE " + DUTY + " SET oyuncu=?, dakika=dakika+?, aktif=aktif+?, gizli=gizli+? WHERE gun=? AND uuid=?")) {
                s.setString(1, t.name);
                s.setInt(2, t.minutes);
                s.setInt(3, t.active);
                s.setInt(4, t.hidden);
                s.setString(5, day);
                s.setString(6, t.uuid);
                if (s.executeUpdate() > 0) {
                    continue;
                }
            }
            try (PreparedStatement s = connection.prepareStatement("INSERT INTO " + DUTY + " (gun, uuid, oyuncu, dakika, aktif, gizli) VALUES (?,?,?,?,?,?)")) {
                s.setString(1, day);
                s.setString(2, t.uuid);
                s.setString(3, t.name);
                s.setInt(4, t.minutes);
                s.setInt(5, t.active);
                s.setInt(6, t.hidden);
                s.executeUpdate();
            }
        }
    }

    // ------------------------------------------------------------------ VPN engelinin sordugu adresler

    /** Eskileri siler, kalanlari okur. */
    List<Vpn.Verdict> addresses(long since) throws SQLException, ClassNotFoundException, IOException {
        connect();
        List<Vpn.Verdict> out = new ArrayList<>();
        try (Statement s = connection.createStatement()) {
            s.executeUpdate("DELETE FROM " + ADDRESSES + " WHERE zaman<" + since);
            try (ResultSet r = s.executeQuery("SELECT ip, tur, saglayici, ulke, risk, zaman FROM " + ADDRESSES + " ORDER BY zaman DESC LIMIT 20000")) {
                while (r.next()) {
                    try {
                        out.add(new Vpn.Verdict(r.getString(1), Vpn.Kind.valueOf(r.getString(2)), r.getString(3), r.getString(4), r.getInt(5), r.getLong(6)));
                    } catch (IllegalArgumentException ignored) {
                        // Taninmayan tur: yeniden sorulur
                    }
                }
            }
        }
        return out;
    }

    void address(Vpn.Verdict v) throws SQLException, ClassNotFoundException, IOException {
        connect();
        try (PreparedStatement s = connection.prepareStatement("REPLACE INTO " + ADDRESSES + " (ip, tur, saglayici, ulke, risk, zaman) VALUES (?,?,?,?,?,?)")) {
            s.setString(1, v.address);
            s.setString(2, v.kind.name());
            s.setString(3, v.provider);
            s.setString(4, v.country);
            s.setInt(5, v.risk);
            s.setLong(6, v.time);
            s.executeUpdate();
        }
    }

    void forgetAddresses() throws SQLException, ClassNotFoundException, IOException {
        connect();
        try (Statement s = connection.createStatement()) {
            s.executeUpdate("DELETE FROM " + ADDRESSES);
        }
    }

    // ------------------------------------------------------------------ karne

    /** Yetkilinin sayilan isleri; kendiliginden verilen cezalarin turu bunlarin disindadir. */
    private static final String DEEDS = "('yetkili-ban', 'ip-ban', 'mute', 'uyari', 'yetkili-kick', 'kontrol', 'rapor', 'not', 'af', 'unmute')";

    List<Log.Card> cards(long since) throws SQLException, ClassNotFoundException, IOException {
        connect();
        Map<String, Log.Card> all = new LinkedHashMap<>();
        try (PreparedStatement s = connection.prepareStatement("SELECT kontrol, tur, COUNT(*), MAX(zaman) FROM " + PUNISHMENTS + " WHERE zaman>? AND tur IN " + DEEDS + " GROUP BY kontrol, tur")) {
            s.setLong(1, since);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String by = r.getString(1);
                    if (by == null || by.equals(Ban.SELF)) {
                        continue;
                    }
                    Log.Card c = all.computeIfAbsent(by.toLowerCase(Locale.ROOT), k -> new Log.Card(by));
                    int n = r.getInt(3);
                    c.last = Math.max(c.last, r.getLong(4));
                    switch (r.getString(2)) {
                        case "yetkili-ban":
                        case "ip-ban":
                            c.bans += n;
                            break;
                        case "mute":
                            c.mutes += n;
                            break;
                        case "uyari":
                            c.warnings += n;
                            break;
                        case "yetkili-kick":
                            c.kicks += n;
                            break;
                        case "kontrol":
                            c.controls += n;
                            break;
                        case "rapor":
                            c.reports += n;
                            break;
                        case "not":
                            c.notes += n;
                            break;
                        default:
                            c.lifted += n;
                    }
                }
            }
        }
        try (PreparedStatement s = connection.prepareStatement("SELECT uuid, MAX(oyuncu), SUM(dakika), SUM(aktif), SUM(gizli) FROM " + DUTY + " WHERE gun>=? GROUP BY uuid")) {
            s.setString(1, since <= 0 ? "" : day(since));
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    String name = r.getString(2);
                    Log.Card c = all.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> new Log.Card(name));
                    c.uuid = r.getString(1);
                    c.minutes += r.getInt(3);
                    c.active += r.getInt(4);
                    c.hidden += r.getInt(5);
                }
            }
        }
        List<Log.Card> out = new ArrayList<>(all.values());
        out.sort(Comparator.comparingInt((Log.Card c) -> -c.total()).thenComparingInt(c -> -c.active).thenComparing(c -> c.name));
        return out;
    }

    List<Log.Deed> deeds(String by, int limit) throws SQLException, ClassNotFoundException, IOException {
        connect();
        List<Log.Deed> out = new ArrayList<>();
        try (PreparedStatement s = connection.prepareStatement("SELECT zaman, tur, oyuncu, sebep, detay FROM " + PUNISHMENTS + " WHERE " + same("kontrol") + " AND tur IN " + DEEDS + " ORDER BY zaman DESC, id DESC LIMIT ?")) {
            s.setString(1, by);
            s.setInt(2, limit);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    Log.Deed d = new Log.Deed();
                    d.time = r.getLong(1);
                    d.kind = r.getString(2);
                    d.player = r.getString(3);
                    d.reason = r.getString(4);
                    d.detail = r.getString(5);
                    out.add(d);
                }
            }
        }
        return out;
    }

    /** Sebep (kucuk harf) -> kac kez cezalandirildi. Yetkilinin geri aldigi ban ve mute sayilmaz. */
    Map<String, Integer> causes(String player, String uuid, long since) throws SQLException, ClassNotFoundException, IOException {
        connect();
        Map<String, Integer> out = new HashMap<>();
        boolean id = uuid != null && !uuid.equals(Ban.UNKNOWN);
        try (PreparedStatement s = connection.prepareStatement("SELECT tur, sebep FROM " + PUNISHMENTS + " WHERE (" + same("oyuncu") + (id ? " OR uuid=?" : "") + ") AND zaman>? ORDER BY zaman, id")) {
            s.setString(1, player);
            if (id) {
                s.setString(2, uuid);
            }
            s.setLong(id ? 3 : 2, since);
            try (ResultSet r = s.executeQuery()) {
                String ban = null, mute = null;
                while (r.next()) {
                    String kind = r.getString(1), why = String.valueOf(r.getString(2)).toLowerCase(Locale.ROOT);
                    if (kind.equals("af") || kind.equals("unmute")) {
                        String undone = kind.equals("af") ? ban : mute;
                        if (undone != null) {
                            out.computeIfPresent(undone, (k, n) -> n > 1 ? n - 1 : null);
                        }
                        ban = kind.equals("af") ? null : ban;
                        mute = kind.equals("unmute") ? null : mute;
                        continue;
                    }
                    if (Arrays.asList("yetkili-ban", "mute", "oto-mute", "uyari", "yetkili-kick").contains(kind)) {
                        out.merge(why, 1, Integer::sum);
                        mute = kind.endsWith("mute") ? why : mute;
                        ban = kind.equals("yetkili-ban") ? why : ban;
                    } else if (!Arrays.asList("kontrol", "not", "rapor").contains(kind)) {
                        // Korumanin kendi bani: affi, yetkilinin daha onceki banini silmesin
                        ban = null;
                    }
                }
            }
        }
        return out;
    }

    void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // Kapaniyor
            }
        }
    }

    // ------------------------------------------------------------------ gunluk dosyalar

    static String day(long time) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(time);
    }

    /**
     * Gunluk dosyalardaki suresi dolmus satirlari siler. Butunu eskiyen dosya kaldirilir, sinir gunun ortasindaysa yalnizca
     * eski satirlar atilir.
     */
    static void pruneFiles(File folder, long cutoff) throws IOException {
        File[] files = folder.listFiles((d, n) -> n.matches("\\d{4}-\\d{2}-\\d{2}\\.log"));
        if (files == null) {
            return;
        }
        String limit = day(cutoff) + ".log";
        for (File f : files) {
            int c = f.getName().compareTo(limit);
            if (c < 0) {
                Files.deleteIfExists(f.toPath());
            } else if (c == 0) {
                pruneDay(f, cutoff);
            }
        }
    }

    private static void pruneDay(File f, long cutoff) throws IOException {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
        String day = f.getName().substring(0, 10);
        List<String> kept = new ArrayList<>();
        boolean dropped = false;
        for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
            boolean old = false;
            if (line.length() > 10 && line.charAt(0) == '[' && line.charAt(9) == ']') {
                try {
                    old = format.parse(day + " " + line.substring(1, 9)).getTime() + 999 <= cutoff;
                } catch (ParseException ignored) {
                    // Elle yazilmis satir: dokunulmaz
                }
            }
            if (old) {
                dropped = true;
            } else {
                kept.add(line);
            }
        }
        if (!dropped) {
            return;
        }
        if (kept.isEmpty()) {
            Files.deleteIfExists(f.toPath());
            return;
        }
        Path temp = f.toPath().resolveSibling(f.getName() + ".yeni");
        Files.write(temp, kept, StandardCharsets.UTF_8);
        Files.move(temp, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
