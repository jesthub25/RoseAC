package org.jestron.roseac.violation;

/** Tek yasak. Kaldirilan ve suresi dolan yasaklar gecmis olarak durur. */
public final class Ban {

    /** Kimligi bilinmeyen oyuncu: ilk giris denemesinde adindan taninir. */
    static final String UNKNOWN = "-";
    /** Bu yasak bir oyuncuya degil, adrese. */
    static final String ADDRESS = "ip";
    /** Kendi verdigi yasaklarda yetkili yerine yazar. */
    public static final String SELF = "RoseAC";

    /** Veritabanindaki sira; henuz yazilmadiysa 0. */
    volatile long id;
    public volatile String uuid = UNKNOWN;
    public volatile String name = "";
    /** IP yasaginda yasakli adres; oyuncu yasaginda o anki adresi (yan hesabi tanimak icin) ya da bos. */
    public String ip = "";
    public String reason = "";
    public String by = "";
    /** Nereden verildi: Oyun, Konsol, Discord, Hile kontrolü ya da yakalayan kontrolun adi. */
    public String source = "";
    /** Susturmada cezaya yol acan ileti; yoksa bos. */
    public String message = "";
    public long time;
    /** Bittigi an; 0 = suresiz. */
    public long until;
    /** Kaldiran; yururlukteyse null. */
    public volatile String removedBy;
    public volatile long removedAt;
    public volatile String removedReason = "";

    public Ban() {
    }

    public Ban(String uuid, String name, String ip, String reason, String by, String source, long time, long ms) {
        this.uuid = uuid == null || uuid.isEmpty() ? UNKNOWN : uuid;
        this.name = name;
        this.ip = ip == null ? "" : ip;
        this.reason = reason;
        this.by = by;
        this.source = source;
        this.time = time;
        this.until = ms > 0 ? time + ms : 0;
    }

    public boolean active(long now) {
        return removedBy == null && (until == 0 || until > now);
    }

    /** Verilen sure (ms); 0 = suresiz. */
    public long length() {
        return until == 0 ? 0 : Math.max(1, until - time);
    }

    /** Kalan sure (ms); 0 = suresiz. */
    public long left(long now) {
        return until == 0 ? 0 : Math.max(1, until - now);
    }

    /** Oyuncunun kimligi biliniyor mu. */
    public boolean known() {
        return !uuid.equals(UNKNOWN) && !address();
    }

    /** IP yasagi mi. */
    public boolean address() {
        return uuid.equals(ADDRESS);
    }

    /** Yasak numarasi; veritabanina henuz yazilmadiysa 0. */
    public long number() {
        return id;
    }

    /** Listelerde gorunen ad: adres acikca yazilmaz. */
    public String shown() {
        return !address() ? name : (name.isEmpty() ? "" : name + " ") + "[" + mask(ip) + "]";
    }

    /** 85.104.12.7 -> 85.104.*.* */
    public static String mask(String ip) {
        String[] p = ip.split("[.:]");
        return p.length < 3 ? "*" : p[0] + (ip.indexOf(':') < 0 ? "." + p[1] + ".*.*" : ":" + p[1] + ":*");
    }
}
