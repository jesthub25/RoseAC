package org.jestron.roseac.violation;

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

    private final String url;
    private final Properties login;
    private final boolean mysql;
    private final File file;
    /** Kaydin omru (ms); 0 = silinmez. */
    final long keepViolations;
    final long keepPunishments;
    /** Yalnizca yasak tablosu: yasaklar kayitlardan ayri dosyada durur, kayit silmek banlari kaldirmaz. */
    private final boolean bans;
    private Connection connection;
    /** Son sikistirmadan beri silinen satir (MySQL). */
    private int removed;
    private long lastOptimize = System.currentTimeMillis();

    private Store(String url, Properties login, boolean mysql, File file, long keepViolations, long keepPunishments, boolean bans) {
        this.url = url;
        this.login = login;
        this.mysql = mysql;
        this.file = file;
        this.keepViolations = keepViolations;
        this.keepPunishments = keepPunishments;
        this.bans = bans;
    }

    static Store sqlite(File file, long keepViolations, long keepPunishments) {
        return new Store("jdbc:sqlite:" + file.getAbsolutePath(), new Properties(), false, file, keepViolations, keepPunishments, false);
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
        return new Store("jdbc:mysql://" + host + ":" + port + "/" + database, p, true, null, keepViolations, keepPunishments, false);
    }

    /** Yalnizca yasaklarin dosyasi. */
    static Store bans(File file) {
        return new Store("jdbc:sqlite:" + file.getAbsolutePath(), new Properties(), false, file, 0, 0, true);
    }

    /** Ayni MySQL'e ayri baglanan, yalnizca yasaklari tutan depo. */
    Store forBans() {
        return new Store(url, login, true, null, 0, 0, true);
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
                s.execute("PRAGMA synchronous=" + (bans ? "FULL" : "NORMAL"));
                // Silinen satirin icerigi sifirlanir, dosyadan geri getirilemez
                s.execute("PRAGMA secure_delete=ON");
            }
            if (bans) {
                s.execute("CREATE TABLE IF NOT EXISTS " + BanTable.NAME + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), ad VARCHAR(32), ip VARCHAR(45), "
                        + "sebep VARCHAR(255), yetkili VARCHAR(32), kaynak VARCHAR(48), bitis BIGINT, kaldiran VARCHAR(32), kaldirma_zamani BIGINT, kaldirma_sebebi VARCHAR(255)" + end);
                index(s, "roseac_yasak_ad", BanTable.NAME + "(ad)");
                index(s, "roseac_yasak_uuid", BanTable.NAME + "(uuid)");
                return connection;
            }
            s.execute("CREATE TABLE IF NOT EXISTS " + VIOLATIONS + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "vl DOUBLE, detay VARCHAR(255), ping INT, tps DOUBLE, dunya VARCHAR(64), x INT, y INT, z INT" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + PUNISHMENTS + " (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "tur VARCHAR(32), sebep VARCHAR(255), detay VARCHAR(255)" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + ReportTable.NAME + " (id " + id + ", zaman BIGINT, hedef_uuid VARCHAR(36), hedef VARCHAR(32), uuid VARCHAR(36), "
                    + "oyuncu VARCHAR(32), sebep VARCHAR(255), yer VARCHAR(128), olcum VARCHAR(128)" + end);
            index(s, "roseac_ihlal_oyuncu", VIOLATIONS + "(oyuncu, zaman)");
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
            o.punishments = (int) number(s, "SELECT COUNT(*) FROM " + PUNISHMENTS + " WHERE tur NOT IN ('not', 'kontrol', 'af') AND zaman>" + since);
            top(s, o.topPlayers, "oyuncu", VIOLATIONS + " WHERE zaman>" + from);
            top(s, o.topChecks, "kontrol", VIOLATIONS + " WHERE zaman>" + from);
            top(s, o.kinds, "tur", PUNISHMENTS + " WHERE tur NOT IN ('not', 'kontrol', 'af') AND zaman>" + since);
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
