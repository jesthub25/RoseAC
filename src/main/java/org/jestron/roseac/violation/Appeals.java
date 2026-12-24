package org.jestron.roseac.violation;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Ban itirazlari. Itiraz kodu yalniz yasakli hesapla girmeye calisanin ekraninda yazar: baskasinin yerine itiraz edilemez.
 * Kod saklanmaz, yasaktan ve veritabanindaki gizli anahtardan hesaplanir; ayni MySQL'i kullanan sunucularda da ayni cikar.
 */
public final class Appeals {

    public enum Status {
        ACIK, KABUL, RET, KISALTILDI,
        /** Yasak baska yoldan kalkti ya da suresi doldu. */
        KAPANDI
    }

    /** Bir itiraz ve o anki yasagin bilgisi. */
    public static final class Appeal {
        public long id;
        public long time;
        public long ban;
        public String uuid = "";
        public String name = "";
        /** Itiraz edenin Discord numarasi. */
        public String user = "";
        public String account = "";
        public String text = "";
        public String proof = "";
        public Status status = Status.ACIK;
        public String by = "";
        public String answer = "";
        public long closed;
        /** Yetkili kanalindaki ileti: "kanal/ileti". */
        public String message = "";
        /** Soru cevap satirlari: "Y" yetkili, "O" oyuncu; sekmeyle ad ve metin. */
        public String talk = "";
        public String reason = "";
        public String banner = "";
        public long banned;
        public long until;

        public boolean open() {
            return status == Status.ACIK;
        }

        /** Yetkilinin son sorusu cevap bekliyor mu. */
        public boolean asked() {
            String[] all = talk.split("\n");
            return open() && all[all.length - 1].startsWith("Y\t");
        }
    }

    /** Itiraz acma sonucu: kabul edildiyse kayit, edilmediyse nedeni. */
    public static final class Outcome {
        public enum Why { TAMAM, ACIK_VAR, ERKEN, HAK_BITTI, COK_ITIRAZ, KALKTI, VERITABANI }

        public final Why why;
        public final Appeal appeal;
        /** ERKEN: ne zaman edebilecegi. */
        public final long when;

        Outcome(Why why, Appeal appeal, long when) {
            this.why = why;
            this.appeal = appeal;
            this.when = when;
        }
    }

    private static final String TABLE = "roseac_itiraz";
    private static final String INFO = "roseac_bilgi";
    private static final String COLUMNS = "zaman, yasak, uuid, oyuncu, discord, hesap, metin, ek, durum, yetkili, cevap, kapanis, ileti, sohbet, sebep, yasaklayan, yasak_zamani, yasak_bitis";
    /** Karisan harfler (0/O, 1/I/L) yok. */
    private static final String LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int LENGTH = 7;
    /** Bir Discord hesabinin ayni anda acik itirazi. */
    private static final int OPEN = 3;

    private final Bans bans;
    private volatile byte[] secret;
    private volatile long tried;
    private Connection made;

    Appeals(Bans bans) {
        this.bans = bans;
    }

    // ------------------------------------------------------------------ kod

    /** Yasagin itiraz kodu; gizli anahtar henuz okunmadiysa bos. */
    public String code(Ban b) {
        byte[] key = secret;
        if (key == null) {
            prime();
            return "";
        }
        return code(key, b);
    }

    static String code(byte[] key, Ban b) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(key, "HmacSHA256"));
            // Numarasi sonradan belli olur, zamani ve sahibi degismez
            byte[] h = m.doFinal((b.time + "|" + b.name.toLowerCase(Locale.ROOT) + "|" + (b.address() ? b.ip : "")).getBytes(StandardCharsets.UTF_8));
            long n = 0;
            for (int i = 0; i < 7; i++) {
                n = n << 8 | h[i] & 0xFF;
            }
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < LENGTH; i++, n /= LETTERS.length()) {
                s.append(LETTERS.charAt((int) (n % LETTERS.length())));
            }
            return s.toString();
        } catch (GeneralSecurityException e) {
            return "";
        }
    }

    /** Kodun sahibi olan yururlukteki yasak; yoksa null. */
    public Ban find(String typed) {
        String t = typed.toUpperCase(Locale.ENGLISH).replace('\u0130', 'I').replaceAll("[^A-Z0-9]", "");
        byte[] key = secret;
        if (key == null || t.length() != LENGTH) {
            prime();
            return null;
        }
        for (Ban b : bans.list()) {
            if (code(key, b).equals(t)) {
                return b;
            }
        }
        return null;
    }

    /** Gizli anahtar okundu mu; okunmadiysa itiraz alinamaz. */
    public boolean ready() {
        if (secret == null) {
            prime();
        }
        return secret != null;
    }

    /** Gizli anahtari hazirlar; ulasilamiyorsa 15 saniyede bir yeniden denenir. */
    private void prime() {
        prime(false);
    }

    void prime(boolean force) {
        long now = System.currentTimeMillis();
        if (force || now - tried > 15_000L) {
            tried = now;
            bans.query((c, mysql) -> {
                prepare(c, mysql);
                return true;
            }, x -> { });
        }
    }

    /** Yasak is parcaciginda. */
    private void prepare(Connection c, boolean mysql) throws SQLException {
        if (made == c) {
            return;
        }
        String end = mysql ? ") DEFAULT CHARSET=utf8mb4" : ")";
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS " + TABLE + " (id " + (mysql ? "BIGINT PRIMARY KEY AUTO_INCREMENT" : "INTEGER PRIMARY KEY AUTOINCREMENT")
                    + ", zaman BIGINT, yasak BIGINT, uuid VARCHAR(36), oyuncu VARCHAR(32), discord VARCHAR(24), hesap VARCHAR(64), metin TEXT, ek TEXT, durum VARCHAR(16), yetkili VARCHAR(32), "
                    + "cevap VARCHAR(500), kapanis BIGINT, ileti VARCHAR(48), sohbet TEXT, sebep VARCHAR(255), yasaklayan VARCHAR(32), yasak_zamani BIGINT, yasak_bitis BIGINT" + end);
            s.execute("CREATE TABLE IF NOT EXISTS " + INFO + " (ad VARCHAR(32) PRIMARY KEY, deger VARCHAR(255)" + end);
        }
        String key = read(c);
        if (key == null) {
            byte[] b = new byte[24];
            new SecureRandom().nextBytes(b);
            StringBuilder hex = new StringBuilder();
            for (byte x : b) {
                hex.append(String.format("%02x", x & 0xFF));
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO " + INFO + " (ad, deger) VALUES ('itiraz', ?)")) {
                s.setString(1, hex.toString());
                s.executeUpdate();
            } catch (SQLException e) {
                // Ayni anda baska sunucu yazdiysa onunki gecerli
                if (read(c) == null) {
                    throw e;
                }
            }
            key = read(c);
        }
        secret = key == null ? null : key.getBytes(StandardCharsets.US_ASCII);
        made = c;
    }

    private static String read(Connection c) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT deger FROM " + INFO + " WHERE ad='itiraz'")) {
            return r.next() ? r.getString(1) : null;
        }
    }

    // ------------------------------------------------------------------ kayitlar

    private <T> void query(Ledger.Work<T> w, Consumer<T> result) {
        bans.query((c, mysql) -> {
            prepare(c, mysql);
            return w.run(c, mysql);
        }, result);
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static List<Appeal> select(Connection c, String where, Object... args) throws SQLException {
        List<Appeal> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT id, " + COLUMNS + " FROM " + TABLE + " WHERE " + where)) {
            for (int i = 0; i < args.length; i++) {
                s.setObject(i + 1, args[i]);
            }
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    Appeal a = new Appeal();
                    a.id = r.getLong("id");
                    a.time = r.getLong("zaman");
                    a.ban = r.getLong("yasak");
                    a.uuid = cut(r.getString("uuid"), 36);
                    a.name = cut(r.getString("oyuncu"), 32);
                    a.user = cut(r.getString("discord"), 24);
                    a.account = cut(r.getString("hesap"), 64);
                    a.text = cut(r.getString("metin"), 4000);
                    a.proof = cut(r.getString("ek"), 1000);
                    try {
                        a.status = Status.valueOf(r.getString("durum"));
                    } catch (IllegalArgumentException | NullPointerException e) {
                        a.status = Status.KAPANDI;
                    }
                    a.by = cut(r.getString("yetkili"), 32);
                    a.answer = cut(r.getString("cevap"), 500);
                    a.closed = r.getLong("kapanis");
                    a.message = cut(r.getString("ileti"), 48);
                    a.talk = cut(r.getString("sohbet"), 8000);
                    a.reason = cut(r.getString("sebep"), 255);
                    a.banner = cut(r.getString("yasaklayan"), 32);
                    a.banned = r.getLong("yasak_zamani");
                    a.until = r.getLong("yasak_bitis");
                    out.add(a);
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

    /**
     * Yeni itiraz.
     *
     * @param wait  yasaktan sonra beklenecek sure (ms)
     * @param again reddedilenin yeniden edebilmesi icin sure (ms)
     * @param limit ayni yasaga en cok kac itiraz; 0 = sinirsiz
     */
    public void open(Ban b, String user, String account, String text, String proof, long wait, long again, int limit, Consumer<Outcome> result) {
        query((c, mysql) -> {
            long now = System.currentTimeMillis();
            if (!b.active(now) || b.id == 0) {
                return new Outcome(b.id == 0 && b.active(now) ? Outcome.Why.VERITABANI : Outcome.Why.KALKTI, null, 0);
            }
            if (now < b.time + wait) {
                return new Outcome(Outcome.Why.ERKEN, null, b.time + wait);
            }
            List<Appeal> old = select(c, "yasak=? ORDER BY id DESC", b.id);
            if (!old.isEmpty() && old.get(0).open()) {
                return new Outcome(Outcome.Why.ACIK_VAR, old.get(0), 0);
            }
            if (limit > 0 && old.size() >= limit) {
                return new Outcome(Outcome.Why.HAK_BITTI, old.get(0), 0);
            }
            if (!old.isEmpty() && now < old.get(0).closed + again) {
                return new Outcome(Outcome.Why.ERKEN, old.get(0), old.get(0).closed + again);
            }
            if (select(c, "discord=? AND durum='ACIK'", user).size() >= OPEN) {
                return new Outcome(Outcome.Why.COK_ITIRAZ, null, 0);
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO " + TABLE + " (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,'ACIK','','',0,'','',?,?,?,?)")) {
                s.setLong(1, now);
                s.setLong(2, b.id);
                s.setString(3, b.uuid);
                s.setString(4, cut(b.name, 32));
                s.setString(5, cut(user, 24));
                s.setString(6, cut(account, 64));
                s.setString(7, cut(text, 2000));
                s.setString(8, cut(proof, 1000));
                s.setString(9, cut(b.reason, 255));
                s.setString(10, cut(b.by, 32));
                s.setLong(11, b.time);
                s.setLong(12, b.until);
                s.executeUpdate();
            }
            return new Outcome(Outcome.Why.TAMAM, select(c, "yasak=? ORDER BY id DESC", b.id).get(0), 0);
        }, o -> result.accept(o == null ? new Outcome(Outcome.Why.VERITABANI, null, 0) : o));
    }

    /** Bulunamazsa ya da okunamazsa null. */
    public void get(long id, Consumer<Appeal> result) {
        query((c, mysql) -> {
            List<Appeal> l = select(c, "id=?", id);
            return l.isEmpty() ? null : l.get(0);
        }, result);
    }

    /** Karari yalniz ilk veren verir. @return basariliysa itirazin son hali, baskasi karar verdiyse null */
    public void decide(long id, Status status, String by, String answer, Consumer<Appeal> result) {
        query((c, mysql) -> update(c, "durum=?, yetkili=?, cevap=?, kapanis=? WHERE id=? AND durum='ACIK'", status.name(), cut(by, 32), cut(answer, 500), System.currentTimeMillis(), id) == 0
                ? null : select(c, "id=?", id).get(0), result);
    }

    /** Karar uygulanamadi: itiraz yeniden acilir. */
    public void reopen(long id) {
        query((c, mysql) -> update(c, "durum='ACIK', yetkili='', cevap='', kapanis=0 WHERE id=?", id), x -> { });
    }

    /** Soru ya da cevap ekler. @param user doluysa yalniz itirazin sahibi yazabilir. @return son hali; yazilamadiysa null */
    public void say(long id, String user, boolean staff, String name, String text, Consumer<Appeal> result) {
        query((c, mysql) -> {
            List<Appeal> l = select(c, "id=? AND durum='ACIK'", id);
            if (l.isEmpty() || user != null && !l.get(0).user.equals(user) || l.get(0).talk.length() > 6000) {
                return null;
            }
            Appeal a = l.get(0);
            a.talk += (a.talk.isEmpty() ? "" : "\n") + (staff ? "Y" : "O") + "\t" + name.replaceAll("\\s+", " ") + "\t" + cut(text, 1000).replaceAll("\\s+", " ").trim();
            update(c, "sohbet=? WHERE id=?", a.talk, id);
            return a;
        }, result);
    }

    public void placed(long id, String message) {
        query((c, mysql) -> update(c, "ileti=? WHERE id=?", message, id), x -> { });
    }

    /** Discord hesabinin itirazlari, yeniden eskiye; okunamazsa null. */
    public void mine(String user, Consumer<List<Appeal>> result) {
        query((c, mysql) -> select(c, "discord=? ORDER BY id DESC LIMIT 5", user), result);
    }

    /** @param player bossa hepsi. @param open yalniz bekleyenler, eskiden yeniye; degilse yeniden eskiye */
    public void list(String player, boolean open, int limit, Consumer<List<Appeal>> result) {
        String order = open ? " ORDER BY id LIMIT " : " ORDER BY id DESC LIMIT ";
        query((c, mysql) -> player.isEmpty() ? select(c, (open ? "durum='ACIK'" : "durum<>'ACIK'") + order + limit)
                : select(c, "LOWER(oyuncu)=?" + (open ? " AND durum='ACIK'" : "") + order + limit, player.toLowerCase(Locale.ROOT)), result);
    }

    /** Yasak itiraz disinda bitti: bekleyen itirazi kapanir. @return kapananlar */
    public void ended(long ban, String how, Consumer<List<Appeal>> result) {
        query((c, mysql) -> {
            List<Appeal> l = select(c, "yasak=? AND durum='ACIK'", ban);
            for (Appeal a : l) {
                a.status = Status.KAPANDI;
                a.closed = System.currentTimeMillis();
                a.answer = how;
                update(c, "durum='KAPANDI', cevap=?, kapanis=? WHERE id=? AND durum='ACIK'", cut(how, 500), a.closed, a.id);
            }
            return l;
        }, l -> {
            if (l != null) {
                result.accept(l);
            }
        });
    }
}
