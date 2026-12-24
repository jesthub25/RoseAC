package org.jestron.roseac.violation;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.BanRules;
import org.jestron.roseac.config.Punishments;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** RoseAC'nin kendi yasak sistemi. */
public final class Bans extends Ledger {

    /** Ban itirazlari, yasaklarla ayni veritabaninda. */
    public final Appeals appeals;
    /** Destek talepleri. */
    public final Tickets tickets;
    private final Map<String, Long> tries = Collections.synchronizedMap(new LinkedHashMap<>());

    public Bans(RoseAC plugin) {
        super(plugin, BanTable.NAME, "Yasak");
        this.appeals = new Appeals(this);
        this.tickets = new Tickets(this);
        start();
    }

    /** Veritabani acildi (ya da degisti): ilk ban ekraninda da itiraz kodu hazir olsun. */
    @Override
    void opened(BanTable t) {
        appeals.prime(true);
    }

    @Override
    void arrived(Ban b) {
        enforce(b);
    }

    @Override
    void lapsed(Ban b) {
        plugin.discord().unban(b, true);
    }

    @Override
    void gone(Ban b, String how) {
        plugin.discord().banGone(b, how);
    }

    // ------------------------------------------------------------------ degistirme

    static String address(Player p) {
        InetSocketAddress a = p.getAddress();
        return a == null || a.getAddress() == null ? "" : a.getAddress().getHostAddress();
    }

    /** IP adresi mi; Bedrock adlari (".Dede") adres sanilmasin, alan adi sorgusu da yapilmasin. */
    static boolean numeric(String s) {
        return s.matches("\\d{1,3}(?:\\.\\d{1,3}){3}") || s.matches("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*:[0-9a-fA-F:.%\\w]*");
    }

    /**
     * Sunucunun kendi agi: oyuncularin gercek adresi iletilmeyen vekil (BungeeCord) arkasinda herkes ayni adresten gorunur.
     * Boyle bir adres yasaklanmaz ve yan hesap sayilmaz.
     */
    public static boolean local(String ip) {
        if (!numeric(ip)) {
            return true;
        }
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress() || a.getAddress().length == 16 && (a.getAddress()[0] & 0xFE) == 0xFC;
        } catch (UnknownHostException e) {
            return true;
        }
    }

    /** Sunucunun kendi listesindeki yasaklar bir kez iceri alinir. Ana is parcaciginda, acilista. */
    @SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
    public void adopt() {
        List<Ban> found = new ArrayList<>();
        for (BanList.Type type : new BanList.Type[]{BanList.Type.NAME, BanList.Type.IP}) {
            boolean ip = type == BanList.Type.IP;
            try {
                BanList list = Bukkit.getBanList(type);
                for (BanEntry e : (Collection<BanEntry>) (Collection) list.getBanEntries()) {
                    String target = String.valueOf(e.getTarget());
                    if (!ip && !Staff.valid(target) || e.getExpiration() != null && e.getExpiration().getTime() < System.currentTimeMillis()) {
                        continue;
                    }
                    Ban b = new Ban(ip ? Ban.ADDRESS : null, ip ? "" : target, ip ? target : "", e.getReason() == null ? "" : e.getReason(),
                            e.getSource() == null || e.getSource().isEmpty() ? "?" : e.getSource(), "Sunucu listesi", e.getCreated() == null ? System.currentTimeMillis() : e.getCreated().getTime(), 0);
                    b.until = e.getExpiration() == null ? 0 : e.getExpiration().getTime();
                    found.add(b);
                }
            } catch (RuntimeException | LinkageError x) {
                plugin.getLogger().warning("Sunucunun yasak listesi okunamadı: " + x);
            }
        }
        if (found.isEmpty()) {
            return;
        }
        submit(() -> {
            if (!loaded) {
                return;
            }
            int n = 0;
            for (Ban b : found) {
                long now = System.currentTimeMillis();
                if ((b.address() ? book.address(b.ip, now) : book.player(null, b.name, now)) == null) {
                    dirty.put(b, null);
                    book.add(b);
                    n++;
                }
            }
            if (n > 0) {
                plugin.getLogger().info("Sunucunun yasak listesinden " + n + " kayıt RoseAC'ye alındı.");
                save();
            }
        });
    }

    /**
     * Sunucunun kendi listesinde de varsa oradan silinir; yoksa affedilen yine giremez. Listeye tek tek bakilir:
     * adi sormak, taninmayan oyuncuda Mojang'i bekletirdi.
     *
     * @return var miydi
     */
    @SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
    static boolean pardon(String what, boolean ip) {
        boolean found = false;
        try {
            BanList list = Bukkit.getBanList(ip ? BanList.Type.IP : BanList.Type.NAME);
            for (BanEntry e : new ArrayList<BanEntry>((Collection) list.getBanEntries())) {
                if (what.equalsIgnoreCase(String.valueOf(e.getTarget()))) {
                    Compat.pardon(list, e);
                    found = true;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            return found;
        }
        return found;
    }

    // ------------------------------------------------------------------ kapida

    /** Oyuncunun gordugu ekran. @param check yakalayan kontrol ya da bos */
    public String screen(Ban b, String check) {
        long now = System.currentTimeMillis();
        String none = plugin.messages().text("yasak.suresiz");
        String text = plugin.messages().text(b.address() ? "yasak.ekran-ip" : "ban.mesaj", "sebep", b.reason, "sure", b.until == 0 ? none : Punishments.format(b.length()),
                "kalan", b.until == 0 ? none : Punishments.format(Math.max(60_000L, b.left(now))), "bitis", b.until == 0 ? none : date(b.until), "tarih", date(b.time),
                "yetkili", b.by, "no", b.id == 0 ? "-" : b.id, "kontrol", check, "oyuncu", b.name);
        // Sahibinin degistirdigi ekranda {itiraz} varsa oraya, yoksa en alta
        String appeal = plugin.discord().appealing() ? appeals.code(b) : "";
        if (!appeal.isEmpty()) {
            String where = plugin.settings().appealInvite;
            appeal = plugin.messages().text(where.isEmpty() ? "itiraz.ekran-davetsiz" : "itiraz.ekran", "kod", appeal, "davet", where);
        }
        return text.contains("{itiraz}") ? text.replace("{itiraz}", appeal) : appeal.isEmpty() ? text : text + "\n" + appeal;
    }

    public static String date(long time) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(time));
    }

    /**
     * Giris is parcaciginda cagrilir.
     *
     * @param trusted yetkili: IP yasagi ona islemez
     * @return atilma ekrani; girebilirse null
     */
    public String check(UUID id, String name, String ip, boolean trusted) {
        try {
            if (!first.await(8, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Yasaklar henüz okunamadı: " + name);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        long now = System.currentTimeMillis();
        String uuid = id.toString();
        Ban b = book.player(uuid, name, now);
        if (b != null && !b.known()) {
            book.learn(b, uuid);
            dirty.put(b, null);
        }
        if (b == null && !trusted) {
            b = book.address(ip, now);
        }
        BanRules rules = plugin.banRules();
        if (b != null) {
            if (rules.tellTries && news("d|" + name.toLowerCase(Locale.ROOT), 300_000L)) {
                plugin.alerts().staff(plugin.messages().text("yasak.denedi", "oyuncu", name, "sebep", b.reason, "kalan", b.until == 0 ? plugin.messages().text("yasak.suresiz") : Punishments.format(b.left(now))));
            }
            return screen(b, "");
        }
        if (rules.neighbours == BanRules.Neighbours.KAPALI || trusted || local(ip)) {
            return null;
        }
        Ban other = book.neighbour(ip, uuid, name, now);
        if (other == null) {
            return null;
        }
        boolean stop = rules.neighbours == BanRules.Neighbours.ENGELLE;
        if (news("y|" + name.toLowerCase(Locale.ROOT), 600_000L)) {
            plugin.alerts().staff(plugin.messages().text(stop ? "yasak.yan-hesap-engel" : "yasak.yan-hesap", "oyuncu", name, "yasakli", other.name, "sebep", other.reason));
            plugin.discord().neighbour(name, other, stop);
        }
        return stop ? plugin.messages().text("yasak.ekran-yan-hesap", "yasakli", other.name) : null;
    }

    /** Ayni haber arka arkaya verilmesin. */
    private boolean news(String key, long every) {
        long now = System.currentTimeMillis();
        synchronized (tries) {
            tries.values().removeIf(t -> now - t > 600_000L);
            Long last = tries.get(key);
            if (last != null && now - last < every) {
                return false;
            }
            tries.put(key, now);
            return true;
        }
    }

    /** Baska sunucudan gelen ya da gec okunan yasak: oyuncu buradaysa cikarilir. */
    private void enforce(Ban b) {
        Sched.later(plugin, () -> remove(b, ""), 1);
    }

    /** Oyundaysa ekrani gosterip atar. Ana (Folia'da genel) is parcaciginda. */
    void remove(Ban b, String check) {
        for (Player p : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            boolean him = b.address() ? address(p).equals(b.ip) && !p.hasPermission("roseac.bakim")
                    : b.known() ? p.getUniqueId().toString().equals(b.uuid) : p.getName().equalsIgnoreCase(b.name);
            if (him) {
                String text = screen(b, check);
                Sched.player(plugin, p, () -> p.kickPlayer(text));
            }
        }
    }

    /** Yasagi verir ve oyundaysa atar; ekranda numara gorunsun diye en cok yarim saniye beklenir. */
    void place(Ban b, String check) {
        AtomicBoolean once = new AtomicBoolean();
        Runnable kick = () -> {
            if (once.compareAndSet(false, true)) {
                remove(b, check);
            }
        };
        if (plugin.isEnabled()) {
            add(b, () -> Sched.later(plugin, kick, 1));
            Sched.later(plugin, kick, 10);
        } else {
            add(b, null);
        }
        if (!b.address()) {
            pardon(b.name, false);
        }
    }
}
