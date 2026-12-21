package org.jestron.roseac.violation;

import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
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
    }

    /** Bir gecmis sayfasi. */
    public static final class Page {
        public final List<Row> rows = new ArrayList<>();
        public int page;
        public int pages;
    }

    private final RoseAC plugin;
    private final Settings settings;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "RoseAC-kayit");
        t.setDaemon(true);
        return t;
    });
    private final boolean mysql;
    private volatile boolean usable;
    private Connection connection;
    private final List<Violations.Record> batch = new ArrayList<>();
    private boolean scheduled;
    private long lastError;

    public Log(RoseAC plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        this.mysql = settings.database.equals("mysql");
        this.usable = mysql || settings.database.equals("sqlite");
        worker.execute(this::open);
    }

    public boolean database() {
        return usable;
    }

    private void open() {
        if (usable) {
            try {
                connect();
                clean();
            } catch (SQLException | ClassNotFoundException | IOException e) {
                usable = false;
                plugin.getLogger().warning("Veritabanı açılamadı, yalnızca dosyaya yazılacak: " + e.getMessage());
            }
        }
        if (settings.fileLog && settings.keepDays > 0) {
            File[] old = new File(plugin.getDataFolder(), "kayitlar").listFiles((d, n) -> n.endsWith(".log"));
            if (old != null) {
                for (File f : old) {
                    if (System.currentTimeMillis() - f.lastModified() > settings.keepDays * 86_400_000L && !f.delete()) {
                        plugin.getLogger().warning("Eski kayıt silinemedi: " + f.getName());
                    }
                }
            }
        }
    }

    private void connect() throws SQLException, ClassNotFoundException, IOException {
        if (connection != null && !connection.isClosed() && (!mysql || connection.isValid(2))) {
            return;
        }
        if (mysql) {
            try {
                Class.forName("com.mysql.cj.jdbc.Driver");
            } catch (ClassNotFoundException e) {
                Class.forName("com.mysql.jdbc.Driver");
            }
            Properties p = new Properties();
            p.setProperty("user", settings.mysqlUser);
            p.setProperty("password", settings.mysqlPassword);
            p.setProperty("useSSL", "false");
            p.setProperty("allowPublicKeyRetrieval", "true");
            p.setProperty("characterEncoding", "utf8");
            p.setProperty("connectTimeout", "8000");
            connection = DriverManager.getConnection("jdbc:mysql://" + settings.mysqlHost + ":" + settings.mysqlPort + "/" + settings.mysqlDatabase, p);
        } else {
            Class.forName("org.sqlite.JDBC");
            Files.createDirectories(plugin.getDataFolder().toPath());
            connection = DriverManager.getConnection("jdbc:sqlite:" + new File(plugin.getDataFolder(), "kayitlar.db").getAbsolutePath());
        }
        String id = mysql ? "BIGINT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        try (Statement s = connection.createStatement()) {
            if (!mysql) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=NORMAL");
            }
            s.execute("CREATE TABLE IF NOT EXISTS roseac_ihlal (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "vl DOUBLE, detay VARCHAR(255), ping INT, tps DOUBLE, dunya VARCHAR(64), x INT, y INT, z INT)");
            s.execute("CREATE TABLE IF NOT EXISTS roseac_ceza (id " + id + ", zaman BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), kontrol VARCHAR(32), "
                    + "tur VARCHAR(32), sebep VARCHAR(255), detay VARCHAR(255))");
            index(s, "roseac_ihlal_oyuncu", "roseac_ihlal(oyuncu, zaman)");
            index(s, "roseac_ceza_uuid", "roseac_ceza(uuid, zaman)");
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

    private void clean() throws SQLException {
        if (settings.keepDays <= 0) {
            return;
        }
        try (PreparedStatement s = connection.prepareStatement("DELETE FROM roseac_ihlal WHERE zaman < ?")) {
            s.setLong(1, System.currentTimeMillis() - settings.keepDays * 86_400_000L);
            s.executeUpdate();
        }
    }

    // ------------------------------------------------------------------ yazma

    void violation(Violations.Record r) {
        synchronized (batch) {
            if (batch.size() < 5000) {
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
        if (list.isEmpty()) {
            return;
        }
        List<String> lines = new ArrayList<>(list.size());
        SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
        for (Violations.Record r : list) {
            lines.add(String.format(Locale.ROOT, "[%s] %s | %s | VL %.1f/%.0f | %s | ping=%d tps=%.1f | %s %d %d %d", f.format(new Date(r.time)),
                    r.player, r.check, r.vl, r.limit, r.detail, r.ping, r.tps, r.world, r.x, r.y, r.z));
        }
        write(lines);
        if (!usable) {
            return;
        }
        try {
            connect();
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
            connection.setAutoCommit(true);
        } catch (SQLException | ClassNotFoundException | IOException e) {
            error(e);
        }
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

    private void write(List<String> lines) {
        if (!settings.fileLog) {
            return;
        }
        Path p = new File(plugin.getDataFolder(), "kayitlar/" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".log").toPath();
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

    void punishment(Violations.Record r, String kind, String reason) {
        submit(() -> {
            flush();
            List<String> lines = new ArrayList<>();
            lines.add(String.format(Locale.ROOT, "[%s] >>> CEZA %s | %s | %s | VL %.1f | %s", new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date(r.time)),
                    r.player, kind, r.check, r.vl, r.detail));
            write(lines);
            if (!usable) {
                return;
            }
            try {
                connect();
                try (PreparedStatement s = connection.prepareStatement("INSERT INTO roseac_ceza (zaman, uuid, oyuncu, kontrol, tur, sebep, detay) VALUES (?,?,?,?,?,?,?)")) {
                    s.setLong(1, r.time);
                    s.setString(2, r.uuid);
                    s.setString(3, r.player);
                    s.setString(4, r.check);
                    s.setString(5, kind);
                    s.setString(6, cut(reason));
                    s.setString(7, cut(r.detail));
                    s.executeUpdate();
                }
            } catch (SQLException | ClassNotFoundException | IOException e) {
                error(e);
            }
        });
    }

    // ------------------------------------------------------------------ okuma (sonuc arka plan is parcaciginda gelir)

    void punishments(String uuid, String kind, long since, IntConsumer result) {
        submit(() -> {
            int n = 0;
            try {
                connect();
                try (PreparedStatement s = connection.prepareStatement("SELECT COUNT(*) FROM roseac_ceza WHERE uuid=? AND tur=? AND zaman>?")) {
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

    public void history(String player, int page, int size, Consumer<Page> result) {
        submit(() -> {
            flush();
            Page out = new Page();
            try {
                connect();
                int total = 0;
                try (PreparedStatement s = connection.prepareStatement("SELECT COUNT(*) FROM roseac_ihlal WHERE LOWER(oyuncu)=?")) {
                    s.setString(1, player.toLowerCase(Locale.ROOT));
                    try (ResultSet rs = s.executeQuery()) {
                        total = rs.next() ? rs.getInt(1) : 0;
                    }
                }
                out.pages = Math.max(1, (total + size - 1) / size);
                out.page = Math.max(1, Math.min(page, out.pages));
                try (PreparedStatement s = connection.prepareStatement("SELECT zaman, kontrol, vl, detay FROM roseac_ihlal WHERE LOWER(oyuncu)=? ORDER BY id DESC LIMIT ? OFFSET ?")) {
                    s.setString(1, player.toLowerCase(Locale.ROOT));
                    s.setInt(2, size);
                    s.setInt(3, (out.page - 1) * size);
                    try (ResultSet rs = s.executeQuery()) {
                        while (rs.next()) {
                            Row r = new Row();
                            r.time = rs.getLong(1);
                            r.check = rs.getString(2);
                            r.vl = rs.getDouble(3);
                            r.detail = rs.getString(4);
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
        worker.execute(() -> {
            flush();
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    // Kapaniyor
                }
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
