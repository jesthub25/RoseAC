package org.jestron.roseac.control;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.boss.BossBar;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Suren bir hile kontrolu. Yalnizca ana (Folia'da genel) is parcaciginda degisir. */
public final class Session {

    enum Stage {
        /** Ekranda /kontrol ve /itiraf yazisi. */
        CAGRI,
        /** AnyDesk kodu bekleniyor. */
        KOD,
        /** Kod geldi, sure durdu; karar yetkilide. */
        INCELEME
    }

    public final UUID player;
    public final String name;
    public final long started = System.currentTimeMillis();
    final Areas.Area area;
    /** Oyundaki yetkili; kontrol Discord'dan yurutuluyorsa null. */
    volatile UUID staff;
    /** Kontrolu Discord'dan yurutenin kullanici numarasi; oyundan yurutuluyorsa null. */
    volatile String remote;
    /** Discord'dakinin son islemi (ms). */
    volatile long touched = System.currentTimeMillis();
    /** Bittiyse sonucu; suruyorsa null. */
    volatile String result;
    volatile boolean cleared;
    volatile boolean cancelled;
    /** Onceki kontroller, tek satir; yoksa bos. */
    volatile String past = "";
    public volatile String staffName;
    volatile Stage stage = Stage.CAGRI;
    /** Asamanin kalan ve toplam suresi (sn). */
    volatile int left;
    volatile int total;
    /** Gelen kod; yoksa null. */
    volatile String code;

    /** Kontrolden onceki yerleri ve oyuncunun durumu. */
    volatile Point from;
    volatile Point staffFrom;
    /** Degistirildiyse eski oyun modu. */
    volatile GameMode mode;
    volatile boolean flew;

    /** Yetkili cikis izni verdi. */
    volatile boolean mayLeave;
    /** Kendisi cikmadi, atildi. */
    volatile boolean kicked;
    /** Toplam disarida kaldigi sure (sn). */
    int away;
    int staffAway;
    /** Baska bir yoldan yasaklandi: kim, ne zaman. */
    volatile String bannedBy = "";
    volatile long bannedAt;
    /** Itiraf ederse alacagi yasak; daha once de itiraf ettiyse uzundur. */
    final Rules.Ban confession;
    /** Ilk /itiraf ani; onay icin ikincisi beklenir. */
    long confessedAt;

    final BossBar bar;
    private final List<String> lines = new ArrayList<>();

    Session(UUID player, String name, UUID staff, String remote, String staffName, Areas.Area area, BossBar bar, int call, Rules.Ban confession) {
        this.player = player;
        this.name = name;
        this.staff = staff;
        this.remote = remote;
        this.staffName = staffName;
        this.area = area;
        this.bar = bar;
        this.left = call;
        this.total = call;
        this.confession = confession;
    }

    void stage(Stage s, int seconds) {
        stage = s;
        left = seconds;
        total = Math.max(1, seconds);
    }

    public boolean waiting() {
        return stage != Stage.INCELEME;
    }

    public boolean mayLeave() {
        return mayLeave;
    }

    /** Kod geldiyse kendisi; yoksa null. */
    public String code() {
        return code;
    }

    /** AnyDesk kodu ya da itiraf bekleniyor degil, ilk cagri mi. */
    public boolean calling() {
        return stage == Stage.CAGRI;
    }

    /** Asamanin kalan suresi (sn). */
    public int left() {
        return left;
    }

    public String remote() {
        return remote;
    }

    public String area() {
        return area.name;
    }

    public String past() {
        return past;
    }

    /** Bittiyse sonucu; suruyorsa null. */
    public String result() {
        return result;
    }

    public boolean cleared() {
        return cleared;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Kendisi cikmadi, atildi. */
    public boolean kicked() {
        return kicked;
    }

    /** Yetkilisi yerinde mi; Discord'dan yurutulen kontrolde hep dogrudur. */
    public boolean attended() {
        return remote != null || staff != null && Bukkit.getPlayer(staff) != null;
    }

    /** Renksiz kisa durum. */
    public String state() {
        return stage == Stage.CAGRI ? "çağrıldı, " + clock(left) : stage == Stage.KOD ? "kod bekleniyor, " + clock(left) : "inceleniyor";
    }

    static String clock(int s) {
        return s / 60 + ":" + String.format(Locale.ROOT, "%02d", s % 60);
    }

    /** Konusma kaydina satir ekler; kod gizlenir. */
    void line(String text) {
        synchronized (lines) {
            if (lines.size() < 5000) {
                lines.add("[" + new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + "] " + Code.mask(text));
            }
        }
    }

    List<String> lines() {
        synchronized (lines) {
            return new ArrayList<>(lines);
        }
    }
}
