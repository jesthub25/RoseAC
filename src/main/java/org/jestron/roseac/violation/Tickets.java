package org.jestron.roseac.violation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Destek taleplerinin kaydi; yasaklarla ayni veritabaninda. */
public final class Tickets {

    public enum Status {
        ACIK,
        /** Kapatildi ama dokumu ve kanali henuz bitmedi: yeniden baslayinca kalan is yapilir. */
        KAPANIYOR,
        KAPALI
    }

    public static final class Ticket {
        public long id;
        public long time;
        public String topic = "";
        /** Discord sunucusu: ayni veritabanini kullanan baska oyun sunucusu karismasin. */
        public String guild = "";
        /** Kimligi dogrulanmis oyuncu (oyundan acti ya da hesabi eslenmis); degilse bos. */
        public volatile String uuid = "";
        public volatile String name = "";
        public String target = "";
        /** Acanin Discord numarasi; oyundan acan eslenmemis oyuncuda bos. */
        public String user = "";
        public String account = "";
        public String text = "";
        public volatile String channel = "";
        /** Kanaldaki ilk ileti. */
        public volatile String card = "";
        public volatile Status status = Status.ACIK;
        public volatile String owner = "";
        public volatile String ownerId = "";
        public volatile String closer = "";
        public volatile String reason = "";
        public volatile long closed;
        public volatile int stars;
        /** Kayit kanalindaki ileti: "kanal/ileti". */
        public volatile String log = "";
        /** Kisinin onceki talep sayisi; yeniden baslayinca unutulur. */
        public volatile int before;

        public boolean verified() {
            return !uuid.isEmpty();
        }
    }

    /** Yetkilinin ozeti. */
    public static final class Score {
        public final String name;
        public final int closed;
        public final int rated;
        public final double stars;

        Score(String name, int closed, int rated, double stars) {
            this.name = name;
            this.closed = closed;
            this.rated = rated;
            this.stars = stars;
        }
    }

    private static final String TABLE = "roseac_destek";
    private static final String COLUMNS = "zaman, konu, uuid, oyuncu, hedef, discord, hesap, metin, durum, kanal, kart, ilgilenen, ilgilenen_id, kapatan, sebep, kapanis, puan, kayit, sunucu";

    private final Bans bans;
    private Connection made;

    Tickets(Bans bans) {
        this.bans = bans;
    }

    private <T> void query(Ledger.Work<T> w, Consumer<T> result) {
        bans.query((c, mysql) -> {
            if (made != c) {
                try (Statement s = c.createStatement()) {
                    s.execute("CREATE TABLE IF NOT EXISTS " + TABLE + " (id " + (mysql ? "BIGINT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT")
                            + ", zaman BIGINT, konu VARCHAR(32), uuid VARCHAR(36), oyuncu VARCHAR(40), hedef VARCHAR(40), discord VARCHAR(24), hesap VARCHAR(64), metin TEXT, durum VARCHAR(16), "
                            + "kanal VARCHAR(24), kart VARCHAR(24), ilgilenen VARCHAR(40), ilgilenen_id VARCHAR(24), kapatan VARCHAR(40), sebep VARCHAR(500), kapanis BIGINT, puan INT, kayit VARCHAR(48), sunucu VARCHAR(24)"
                            + (mysql ? ") DEFAULT CHARSET=utf8mb4" : ")"));
                }
                made = c;
            }
            return w.run(c, mysql);
        }, result);
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static List<Ticket> select(Connection c, String where, Object... args) throws SQLException {
        List<Ticket> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT id, " + COLUMNS + " FROM " + TABLE + " WHERE " + where)) {
            for (int i = 0; i < args.length; i++) {
                s.setObject(i + 1, args[i]);
            }
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    Ticket t = new Ticket();
                    t.id = r.getLong("id");
                    t.time = r.getLong("zaman");
                    t.topic = cut(r.getString("konu"), 32);
                    t.uuid = cut(r.getString("uuid"), 36);
                    t.name = cut(r.getString("oyuncu"), 40);
                    t.target = cut(r.getString("hedef"), 40);
                    t.user = cut(r.getString("discord"), 24);
                    t.guild = cut(r.getString("sunucu"), 24);
                    t.account = cut(r.getString("hesap"), 64);
                    t.text = cut(r.getString("metin"), 4000);
                    try {
                        t.status = Status.valueOf(r.getString("durum"));
                    } catch (IllegalArgumentException | NullPointerException e) {
                        t.status = Status.KAPALI;
                    }
                    t.channel = cut(r.getString("kanal"), 24);
                    t.card = cut(r.getString("kart"), 24);
                    t.owner = cut(r.getString("ilgilenen"), 40);
                    t.ownerId = cut(r.getString("ilgilenen_id"), 24);
                    t.closer = cut(r.getString("kapatan"), 40);
                    t.reason = cut(r.getString("sebep"), 500);
                    t.closed = r.getLong("kapanis");
                    t.stars = r.getInt("puan");
                    t.log = cut(r.getString("kayit"), 48);
                    out.add(t);
                }
            }
        }
        return out;
    }

    private static int update(Connection c, String set, Object... args) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE " + TABLE + " SET " + set)) {
            for (int i = 0; i < args.length; i++) {
                s.setObject(i + 1, args[i]);
            }
            return s.executeUpdate();
        }
    }

    /** Kaydeder ve numarasini yazar. Sonuc: kisinin onceki talep sayisi; kaydedilemezse null */
    public void add(Ticket t, Consumer<Integer> result) {
        query((c, mysql) -> {
            int before = 0;
            String key = t.user.isEmpty() ? t.uuid : t.user;
            try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM " + TABLE + " WHERE " + (t.user.isEmpty() ? "uuid" : "discord") + "=?")) {
                s.setString(1, key);
                try (ResultSet r = s.executeQuery()) {
                    before = r.next() ? r.getInt(1) : 0;
                }
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO " + TABLE + " (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,'ACIK','','','','','','',0,0,'',?)")) {
                s.setLong(1, t.time);
                s.setString(2, cut(t.topic, 32));
                s.setString(3, t.uuid);
                s.setString(4, cut(t.name, 40));
                s.setString(5, cut(t.target, 40));
                s.setString(6, cut(t.user, 24));
                s.setString(7, cut(t.account, 64));
                s.setString(8, cut(t.text, 4000));
                s.setString(9, cut(t.guild, 24));
                s.executeUpdate();
            }
            // Uretilen anahtari her SQLite surucusu vermiyor
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(mysql ? "SELECT LAST_INSERT_ID()" : "SELECT last_insert_rowid()")) {
                if (!r.next()) {
                    throw new SQLException("talep numarası alınamadı");
                }
                t.id = r.getLong(1);
            }
            return before;
        }, result);
    }

    /** Kanal acilamadi: talep hic olmamis sayilir. */
    public void drop(long id) {
        query((c, mysql) -> {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM " + TABLE + " WHERE id=?")) {
                s.setLong(1, id);
                return s.executeUpdate();
            }
        }, x -> { });
    }

    public void placed(long id, String channel, String card) {
        query((c, mysql) -> update(c, "kanal=?, kart=? WHERE id=?", channel, card, id), x -> { });
    }

    public void logged(long id, String message) {
        query((c, mysql) -> update(c, "kayit=? WHERE id=?", message, id), x -> { });
    }

    public void verified(long id, String uuid, String name) {
        query((c, mysql) -> update(c, "uuid=?, oyuncu=? WHERE id=?", uuid, cut(name, 40), id), x -> { });
    }

    /** Uzerine alir ya da birakir. */
    public void own(long id, String name, String user) {
        query((c, mysql) -> update(c, "ilgilenen=?, ilgilenen_id=? WHERE id=?", cut(name, 40), cut(user, 24), id), x -> { });
    }

    /** Yalniz ilk kapatan gecer. Sonuc: gecti mi; veritabani yoksa null */
    public void close(long id, String by, String reason, long at, Consumer<Boolean> result) {
        query((c, mysql) -> update(c, "durum='KAPANIYOR', kapatan=?, sebep=?, kapanis=? WHERE id=? AND durum='ACIK'", cut(by, 40), cut(reason, 500), at, id) > 0, result);
    }

    public void finished(long id) {
        query((c, mysql) -> update(c, "durum='KAPALI' WHERE id=?", id), x -> { });
    }

    /** Puan bir kez verilir. Sonuc: puanlanan talep; onceden puanlandiysa ya da kisi acan degilse null */
    public void rate(long id, String user, int stars, Consumer<Ticket> result) {
        query((c, mysql) -> {
            if (update(c, "puan=? WHERE id=? AND discord=? AND puan=0 AND durum<>'ACIK'", stars, id, user) == 0) {
                return null;
            }
            return select(c, "id=?", id).get(0);
        }, result);
    }

    /** Bitmemis talepler; okunamazsa null. */
    public void open(String guild, Consumer<List<Ticket>> result) {
        query((c, mysql) -> select(c, "durum<>'KAPALI' AND sunucu=? ORDER BY id", guild), result);
    }

    /** Talepleri kapatanlar, coktan aza. @param since bu andan sonra kapananlar */
    public void scores(long since, Consumer<List<Score>> result) {
        query((c, mysql) -> {
            List<Score> out = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT kapatan, COUNT(*), SUM(CASE WHEN puan>0 THEN 1 ELSE 0 END), SUM(puan) FROM " + TABLE
                    + " WHERE durum<>'ACIK' AND kapanis>=? AND kapatan<>'' GROUP BY kapatan ORDER BY COUNT(*) DESC LIMIT 20")) {
                s.setLong(1, since);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        out.add(new Score(r.getString(1), r.getInt(2), r.getInt(3), r.getInt(3) == 0 ? 0 : r.getDouble(4) / r.getInt(3)));
                    }
                }
            }
            return out;
        }, result);
    }
}
