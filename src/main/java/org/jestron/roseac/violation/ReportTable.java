package org.jestron.roseac.violation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Oyuncu raporlarinin tablosu. Yalnizca kayit is parcaciginda kullanilir; bkz. {@link Log#reports}. */
public final class ReportTable {

    static final String NAME = "roseac_rapor";
    private static final String COLUMNS = "zaman, hedef_uuid, hedef, uuid, oyuncu, sebep, yer, olcum";

    /** Tek rapor. */
    public static final class Report {
        public long time;
        public String targetId;
        public String target;
        public String reporterId;
        public String reporter;
        public String reason;
        /** Rapor anindaki yer ve olcum. */
        public String place;
        public String facts;
    }

    /** Raporlanan oyuncu ve ustundeki raporlar. */
    public static final class Suspect {
        public final String id;
        /** Son rapordaki adi. */
        public String name;
        public int count;
        /** Kac farkli kisi raporlamis. */
        public int people;
        public long last;
        /** Yeniden eskiye. */
        public final List<Report> reports = new ArrayList<>();

        Suspect(String id) {
            this.id = id;
        }
    }

    /** Listenin bir sayfasi. */
    public static final class Page {
        public final List<Suspect> rows = new ArrayList<>();
        /** 0'dan baslar. */
        public int page;
        public int pages;
        /** Raporlanan oyuncu sayisi. */
        public int total;
    }

    private final Connection c;

    ReportTable(Connection c) {
        this.c = c;
    }

    public void add(Report r) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO " + NAME + " (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?)")) {
            s.setLong(1, r.time);
            s.setString(2, r.targetId);
            s.setString(3, r.target);
            s.setString(4, r.reporterId);
            s.setString(5, r.reporter);
            s.setString(6, cut(r.reason, 255));
            s.setString(7, cut(r.place, 128));
            s.setString(8, cut(r.facts, 128));
            s.executeUpdate();
        }
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Bu kisinin bu oyuncuya actigi son raporun ani; yoksa 0. */
    public long last(String target, String reporter) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT MAX(zaman) FROM " + NAME + " WHERE hedef_uuid=? AND uuid=?")) {
            s.setString(1, target);
            s.setString(2, reporter);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? r.getLong(1) : 0;
            }
        }
    }

    /** @param newest true: son raporu en yeni olan en onde; false: once en cok, esitse en yeni rapor edilen */
    public Page page(int page, int size, boolean newest) throws SQLException {
        Page out = new Page();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT COUNT(DISTINCT hedef_uuid) FROM " + NAME)) {
            out.total = r.next() ? r.getInt(1) : 0;
        }
        out.pages = Math.max(1, (out.total + size - 1) / size);
        out.page = Math.max(0, Math.min(page, out.pages - 1));
        Map<String, Suspect> found = new LinkedHashMap<>();
        try (PreparedStatement s = c.prepareStatement("SELECT hedef_uuid, COUNT(*) AS adet, COUNT(DISTINCT uuid) AS kisi, MAX(zaman) AS son FROM " + NAME
                + " GROUP BY hedef_uuid ORDER BY " + (newest ? "son DESC, adet DESC" : "adet DESC, son DESC") + ", hedef_uuid LIMIT ? OFFSET ?")) {
            s.setInt(1, size);
            s.setInt(2, out.page * size);
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    Suspect x = new Suspect(r.getString(1));
                    x.count = r.getInt(2);
                    x.people = r.getInt(3);
                    x.last = r.getLong(4);
                    found.put(x.id, x);
                }
            }
        }
        if (!found.isEmpty()) {
            read("WHERE hedef_uuid IN (" + String.join(",", Collections.nCopies(found.size(), "?")) + ")", found, found.keySet().toArray(new String[0]));
            out.rows.addAll(found.values());
        }
        return out;
    }

    private void read(String where, Map<String, Suspect> to, String... args) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT " + COLUMNS + " FROM " + NAME + " " + where + " ORDER BY zaman DESC, id DESC")) {
            for (int i = 0; i < args.length; i++) {
                s.setString(i + 1, args[i]);
            }
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    Report x = new Report();
                    x.time = r.getLong(1);
                    x.targetId = r.getString(2);
                    x.target = r.getString(3);
                    x.reporterId = r.getString(4);
                    x.reporter = r.getString(5);
                    x.reason = r.getString(6);
                    x.place = r.getString(7);
                    x.facts = r.getString(8);
                    Suspect o = to.computeIfAbsent(x.targetId, Suspect::new);
                    if (o.name == null) {
                        o.name = x.target;
                    }
                    o.reports.add(x);
                }
            }
        }
    }

    /** @param who oyuncu kimligi ya da adi. @return raporu yoksa null */
    public Suspect suspect(String who) throws SQLException {
        String id = who;
        if (who.length() != 36) {
            try (PreparedStatement s = c.prepareStatement("SELECT hedef_uuid FROM " + NAME + " WHERE LOWER(hedef)=? ORDER BY id DESC LIMIT 1")) {
                s.setString(1, who.toLowerCase(Locale.ROOT));
                try (ResultSet r = s.executeQuery()) {
                    if (!r.next()) {
                        return null;
                    }
                    id = r.getString(1);
                }
            }
        }
        Map<String, Suspect> found = new LinkedHashMap<>();
        read("WHERE hedef_uuid=?", found, id);
        Suspect o = found.get(id);
        if (o != null) {
            o.count = o.reports.size();
            o.people = (int) o.reports.stream().map(r -> r.reporterId).distinct().count();
            o.last = o.reports.get(0).time;
        }
        return o;
    }

    /** Oyuncunun butun raporlarini siler. @return silinen satir */
    public int delete(String target) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM " + NAME + " WHERE hedef_uuid=?")) {
            s.setString(1, target);
            return s.executeUpdate();
        }
    }

    int purge(long before) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM " + NAME + " WHERE zaman<=?")) {
            s.setLong(1, before);
            return s.executeUpdate();
        }
    }

    /** Kimlik -> ad, en son raporlanan en onde. */
    public Map<String, String> names() throws SQLException {
        Map<String, String> out = new LinkedHashMap<>();
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT hedef_uuid, MAX(hedef), MAX(zaman) AS son FROM " + NAME
                + " GROUP BY hedef_uuid ORDER BY son DESC")) {
            while (r.next()) {
                out.put(r.getString(1), r.getString(2));
            }
        }
        return out;
    }
}
