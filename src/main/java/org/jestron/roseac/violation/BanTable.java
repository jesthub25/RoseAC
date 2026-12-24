package org.jestron.roseac.violation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Yasak tablosu. Yalnizca {@link Bans} is parcaciginda kullanilir. */
final class BanTable {

    static final String NAME = "roseac_yasak";
    /** Susturmalar ayni bicimde, ayri tabloda durur; onlarda cezaya yol acan ileti de yazilir. */
    static final String MUTES = "roseac_susturma";
    private static final String COLUMNS = "zaman, uuid, oyuncu, ad, ip, sebep, yetkili, kaynak, bitis, kaldiran, kaldirma_zamani, kaldirma_sebebi";
    private static final String ACTIVE = "kaldiran IS NULL AND (bitis=0 OR bitis>?)";

    private final Connection c;
    private final boolean mysql;
    private final String name;
    /** Tabloda ileti sutunu var mi. */
    private final boolean notes;

    BanTable(Connection c, boolean mysql) {
        this(c, mysql, NAME);
    }

    BanTable(Connection c, boolean mysql, String name) {
        this.c = c;
        this.mysql = mysql;
        this.name = name;
        this.notes = name.equals(MUTES);
    }

    /** Yeni yasagi ekler, eskisini gunceller. */
    void save(Ban b) throws SQLException {
        boolean fresh = b.id == 0;
        String columns = COLUMNS + (notes ? ", ileti" : "");
        String sql = fresh ? "INSERT INTO " + name + " (" + columns + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?" + (notes ? ",?" : "") + ")"
                : "UPDATE " + name + " SET " + columns.replace(",", "=?,") + "=? WHERE id=?";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setLong(1, b.time);
            s.setString(2, b.uuid);
            s.setString(3, cut(b.name, 32));
            s.setString(4, cut(b.name.toLowerCase(Locale.ROOT), 32));
            s.setString(5, cut(b.ip, 45));
            s.setString(6, cut(b.reason, 255));
            s.setString(7, cut(b.by, 32));
            s.setString(8, cut(b.source, 48));
            s.setLong(9, b.until);
            s.setString(10, b.removedBy == null ? null : cut(b.removedBy, 32));
            s.setLong(11, b.removedAt);
            s.setString(12, cut(b.removedReason, 255));
            if (notes) {
                s.setString(13, cut(b.message, 255));
            }
            if (!fresh) {
                s.setLong(notes ? 14 : 13, b.id);
            }
            s.executeUpdate();
        }
        if (fresh) {
            // Surucunun kendi yontemi bazi SQLite surumlerinde yok
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(mysql ? "SELECT LAST_INSERT_ID()" : "SELECT last_insert_rowid()")) {
                b.id = r.next() ? r.getLong(1) : 0;
            }
        }
        if (b.removedBy != null) {
            others(b);
        }
    }

    /** Iki sunucu ayni oyuncuyu ayni anda yasakladiysa af hepsini kapsar. */
    private void others(Ban b) throws SQLException {
        String same = b.address() ? "uuid=? AND ip=?" : b.known() ? "uuid=?" : "ad=? AND uuid<>'" + Ban.ADDRESS + "'";
        try (PreparedStatement s = c.prepareStatement("UPDATE " + name + " SET kaldiran=?, kaldirma_zamani=?, kaldirma_sebebi=? WHERE kaldiran IS NULL AND zaman<=? AND " + same)) {
            s.setString(1, cut(b.removedBy, 32));
            s.setLong(2, b.removedAt);
            s.setString(3, cut(b.removedReason, 255));
            s.setLong(4, b.time);
            s.setString(5, b.address() || b.known() ? b.uuid : b.name.toLowerCase(Locale.ROOT));
            if (b.address()) {
                s.setString(6, b.ip);
            }
            s.executeUpdate();
        }
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private List<Ban> read(PreparedStatement s) throws SQLException {
        List<Ban> out = new ArrayList<>();
        try (ResultSet r = s.executeQuery()) {
            while (r.next()) {
                Ban b = new Ban();
                b.id = r.getLong(1);
                b.time = r.getLong(2);
                b.uuid = r.getString(3);
                b.name = r.getString(4);
                b.ip = text(r.getString(5));
                b.reason = text(r.getString(6));
                b.by = text(r.getString(7));
                b.source = text(r.getString(8));
                b.until = r.getLong(9);
                b.removedBy = r.getString(10);
                b.removedAt = r.getLong(11);
                b.removedReason = text(r.getString(12));
                b.message = notes ? text(r.getString(13)) : "";
                out.add(b);
            }
        }
        return out;
    }

    private static String text(String s) {
        return s == null ? "" : s;
    }

    private String select(String where) {
        return "SELECT id, zaman, uuid, oyuncu, ip, sebep, yetkili, kaynak, bitis, kaldiran, kaldirma_zamani, kaldirma_sebebi" + (notes ? ", ileti" : "") + " FROM " + name + " " + where;
    }

    List<Ban> active(long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(select("WHERE " + ACTIVE))) {
            s.setLong(1, now);
            return read(s);
        }
    }

    /** Suresi dolmus ama henuz kapatilmamis yasaklar. */
    List<Ban> due(long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(select("WHERE kaldiran IS NULL AND bitis>0 AND bitis<=?"))) {
            s.setLong(1, now);
            return read(s);
        }
    }

    /** @return bu sunucu mu kapatti; ortak MySQL'de haberi yalniz biri verir */
    boolean expire(Ban b, String why) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE " + name + " SET kaldiran=?, kaldirma_zamani=?, kaldirma_sebebi=? WHERE id=? AND kaldiran IS NULL")) {
            s.setString(1, Ban.SELF);
            s.setLong(2, b.until);
            s.setString(3, why);
            s.setLong(4, b.id);
            return s.executeUpdate() == 1;
        }
    }

    boolean empty() throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT id FROM " + name + " LIMIT 1")) {
            return !r.next();
        }
    }

    /** Yururlukteki yasaklarin numaralari: ortak MySQL'de baska sunucunun degisikligi boyle anlasilir. */
    Set<Long> activeIds(long now) throws SQLException {
        Set<Long> out = new HashSet<>();
        try (PreparedStatement s = c.prepareStatement("SELECT id FROM " + name + " WHERE " + ACTIVE)) {
            s.setLong(1, now);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    out.add(r.getLong(1));
                }
            }
        }
        return out;
    }

    Ban get(long id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(select("WHERE id=?"))) {
            s.setLong(1, id);
            List<Ban> l = read(s);
            return l.isEmpty() ? null : l.get(0);
        }
    }

    /** Oyuncunun butun yasaklari, yeniden eskiye. Adi degismisse kimliginden de bulunur. */
    List<Ban> history(String name, String uuid) throws SQLException {
        boolean id = uuid != null && !uuid.equals(Ban.UNKNOWN);
        try (PreparedStatement s = c.prepareStatement(select("WHERE ad=?" + (id ? " OR uuid=?" : "") + " ORDER BY zaman DESC, id DESC LIMIT 50"))) {
            s.setString(1, name.toLowerCase(Locale.ROOT));
            if (id) {
                s.setString(2, uuid);
            }
            return read(s);
        }
    }

    List<Ban> all() throws SQLException {
        try (PreparedStatement s = c.prepareStatement(select("ORDER BY id"))) {
            return read(s);
        }
    }
}
