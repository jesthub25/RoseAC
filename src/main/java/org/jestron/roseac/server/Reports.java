package org.jestron.roseac.server;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.violation.ReportTable;
import org.jestron.roseac.violation.ReportTable.Report;
import org.jestron.roseac.violation.ReportTable.Suspect;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Oyuncu raporlari. Raporlar veritabanindadir ve kapatilana ya da oyuncu kontrol edilene kadar silinmez; /rapormenu, komutlar ve
 * Discord ayni kaydi kullanir. Sonuclar kayit is parcaciginda gelir.
 */
public final class Reports {

    /** Raporlar neden kapandi. */
    public enum End {
        HAKLI("rapor.sonuc-hakli"), ASILSIZ("rapor.sonuc-asilsiz"), TEMIZ("rapor.sonuc-temiz"), YASAK("rapor.sonuc-yasak");

        /** Raporlayana giden ileti. */
        final String key;

        End(String key) {
            this.key = key;
        }

        /** Raporlar dogru mu cikti. */
        public boolean right() {
            return this == HAKLI || this == YASAK;
        }
    }

    /** Raporlanabilecek oyuncu: cevrimici ya da az once cikmis. */
    public static final class Target {
        final String id;
        public final String name;
        final String place;
        final String facts;
        final long left;

        Target(Player p, PlayerData d, long left) {
            Location l = p.getLocation();
            this.id = p.getUniqueId().toString();
            this.name = p.getName();
            this.place = (l.getWorld() == null ? "?" : l.getWorld().getName()) + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();
            this.facts = d == null ? "" : String.format(Locale.ROOT, "VL %.1f, ping %d ms, CPS %d", d.totalVl(), d.ping(), d.combat.cps());
            this.left = left;
        }
    }

    /** Raporlanan oyuncunun Discord'daki karti. */
    public static final class Card {
        /** Inceleyen yetkili; yoksa bos. */
        public volatile String by = "";
        /** Kanal/ileti; yoksa bos. */
        public volatile String message = "";
    }

    /** /rapor'un sonucu. */
    public static final class Added {
        /** Ayni oyuncuyu yeniden raporlayabilmesi icin kalan sure (ms); 0 ise rapor alindi. */
        public long wait;
        public Report report;
        /** Oyuncunun ustundeki toplam rapor. */
        public int total;
    }

    private static final long REMEMBER = 1_800_000L;

    private final RoseAC plugin;
    /** Raporlayan -> son rapor ani. */
    private final Map<UUID, Long> last = new ConcurrentHashMap<>();
    private final Map<String, Target> gone = new ConcurrentHashMap<>();
    private final Map<String, Card> cards = new ConcurrentHashMap<>();
    /** Raporu olan oyuncular: menu sayaci ve giris haberi veritabanina gitmeden buradan bakar. */
    private volatile Map<String, Suspect> known = new ConcurrentHashMap<>();

    public Reports(RoseAC plugin) {
        this.plugin = plugin;
        for (String line : plugin.state().list("rapor-kartlari")) {
            String[] p = line.split("\\|", -1);
            if (p.length == 3) {
                Card c = new Card();
                c.message = p[1];
                c.by = p[2];
                cards.put(p[0], c);
            }
        }
        carryOver();
        refresh();
    }

    /** 1.4.0'da raporlar durum.yml icindeydi; acik olanlar veritabanina tasinir. */
    private void carryOver() {
        List<String> old = plugin.state().list("raporlar");
        if (old.isEmpty()) {
            return;
        }
        plugin.log().reports(t -> {
            for (String line : old) {
                String[] p = line.split("\\|", -1);
                if (p.length != 11 || !p[2].equals("ACIK") && !p[2].equals("INCELENIYOR") || !p[1].matches("\\d{1,15}")) {
                    continue;
                }
                @SuppressWarnings("deprecation")
                OfflinePlayer target = Bukkit.getOfflinePlayer(p[5]);
                Report r = new Report();
                r.time = Long.parseLong(p[1]);
                r.reporter = p[3];
                r.reporterId = p[4];
                r.target = p[5];
                r.targetId = target.getUniqueId().toString();
                r.place = p[8];
                r.facts = p[9];
                r.reason = p[10];
                t.add(r);
            }
            return true;
        }, ok -> {
            if (ok != null) {
                plugin.state().set("raporlar", null);
            }
        });
    }

    private void refresh() {
        plugin.log().reports(ReportTable::counts, n -> {
            if (n != null) {
                known = new ConcurrentHashMap<>(n);
                // Suresi dolan raporlarin kartlari
                cards.keySet().retainAll(n.keySet());
            }
        });
    }

    private void storeCards() {
        List<String> out = new ArrayList<>();
        cards.forEach((id, c) -> out.add(id + "|" + c.message + "|" + c.by.replace('|', '/')));
        plugin.state().set("rapor-kartlari", out.isEmpty() ? null : out);
    }

    private static String flat(String s) {
        return s.replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
    }

    // ------------------------------------------------------------------ raporlama

    /** @return kac saniye daha beklemeli; 0 ise raporlayabilir */
    public int wait(UUID by) {
        Long t = last.get(by);
        long rest = t == null ? 0 : t + plugin.settings().reportWait * 1000L - System.currentTimeMillis();
        return rest <= 0 ? 0 : (int) Math.ceil(rest / 1000.0);
    }

    /** Oyuncu cikiyor: yarim saat daha adiyla raporlanabilir. */
    public void left(Player p, PlayerData d) {
        if (plugin.vanish().is(p)) {
            // Gizli yetkilinin az once burada oldugu rapordan anlasilmasin
            return;
        }
        long now = System.currentTimeMillis();
        gone.values().removeIf(t -> now - t.left > REMEMBER);
        gone.put(p.getName().toLowerCase(Locale.ROOT), new Target(p, d, now));
    }

    public Target online(Player p) {
        return new Target(p, plugin.data(p), 0);
    }

    /** Cevrimici ya da az once cikmis oyuncu; bilinmiyorsa null. */
    public Target target(String name) {
        Player p = Bukkit.getPlayerExact(name);
        if (p != null) {
            return online(p);
        }
        Target t = gone.get(name.toLowerCase(Locale.ROOT));
        return t == null || System.currentTimeMillis() - t.left > REMEMBER ? null : t;
    }

    /**
     * @param by     raporlayanin kimligi; Discord'dan geldiyse hesabindan turetilen kimlik
     * @param result yazilamadiysa null gelir
     */
    public void add(UUID by, String name, Target target, String reason, Consumer<Added> result) {
        long now = System.currentTimeMillis();
        last.values().removeIf(t -> now - t > 3_600_000L);
        last.put(by, now);
        Report r = new Report();
        r.time = now;
        r.reporter = name;
        r.reporterId = by.toString();
        r.target = target.name;
        r.targetId = target.id;
        r.reason = flat(reason.length() > 200 ? reason.substring(0, 200) : reason);
        r.place = target.place;
        r.facts = target.facts;
        long repeat = plugin.settings().reportRepeat;
        Suspect[] all = {null};
        plugin.log().reports(t -> {
            Added a = new Added();
            long before = repeat > 0 ? t.last(r.targetId, r.reporterId) : 0;
            a.wait = before > 0 ? Math.max(0, before + repeat - now) : 0;
            if (a.wait == 0) {
                t.add(r);
                a.report = r;
                all[0] = t.suspect(r.targetId);
                a.total = all[0].count;
                known.put(r.targetId, all[0].brief());
            }
            return a;
        }, a -> {
            result.accept(a);
            if (all[0] != null) {
                announce(r, a.total);
                plugin.discord().report(all[0], card(r.targetId), true);
            }
        });
    }

    /** Bildirimleri acik yetkililere: tiklayinca raporlarini acar, menu izni olmayani oyuncunun yanina goturur. */
    private void announce(Report r, int total) {
        String text = plugin.messages().text("rapor.yetkili", "adet", total, "oyuncu", r.target, "raporlayan", r.reporter, "sebep", r.reason);
        for (Player x : Bukkit.getOnlinePlayers()) {
            if (!plugin.alerts().enabled(x)) {
                continue;
            }
            boolean menu = x.hasPermission("roseac.rapormenu");
            x.spigot().sendMessage(link(text, (menu ? "/rapormenu " : "/roseac git ") + r.target,
                    plugin.messages().text(menu ? "rapor.ustune-gelince-menu" : "rapor.ustune-gelince", "konum", r.place, "olcum", r.facts, "oyuncu", r.target)));
            Sched.player(plugin, x, () -> Compat.sound(x, "block.note_block.bell", 0.7f, 1f));
        }
        plugin.getLogger().info("Rapor: " + r.reporter + " -> " + r.target + ": " + r.reason + " (toplam " + total + ")");
    }

    // ------------------------------------------------------------------ okuma

    /** Raporu olan oyuncu sayisi. */
    public int open() {
        return known.size();
    }

    public List<String> names() {
        List<String> out = new ArrayList<>();
        known.values().forEach(s -> out.add(s.name));
        return out;
    }

    /** Oyuncu girdi: cok raporluysa yetkililere, kendisi yetkiliyse bekleyen raporlar ona soylenir. */
    public void joined(Player p) {
        if (known.isEmpty()) {
            return;
        }
        Suspect s = known.get(p.getUniqueId().toString());
        int from = plugin.rules().notifyReports;
        if (s != null && from > 0 && s.count >= from) {
            TextComponent c = link(plugin.messages().text("rapor.girdi", "oyuncu", p.getName(), "adet", s.count), "/rapormenu " + p.getName(), plugin.messages().text("rapor.tikla"));
            for (Player x : Bukkit.getOnlinePlayers()) {
                if (x != p && x.hasPermission("roseac.rapormenu") && plugin.alerts().enabled(x)) {
                    x.spigot().sendMessage(c);
                }
            }
        }
        if (p.hasPermission("roseac.rapormenu")) {
            Sched.later(plugin, () -> {
                Suspect top = known.values().stream().max(Comparator.comparingInt((Suspect x) -> x.count).thenComparingLong(x -> x.last)).orElse(null);
                if (top != null && p.isOnline()) {
                    p.spigot().sendMessage(link(plugin.messages().text("rapor.bekleyen", "adet", known.size(), "oyuncu", top.name, "rapor", top.count), "/rapormenu", plugin.messages().text("rapor.tikla")));
                }
            }, 60);
        }
    }

    private static TextComponent link(String text, String command, String hover) {
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command));
        c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(hover))));
        return c;
    }

    /**
     * @param newest true: en yeni rapor onde; false: en cok raporlanan onde, esitse en yeni
     * @param online yalniz su an oyunda olanlar
     */
    public void page(int page, int size, boolean newest, boolean online, Consumer<ReportTable.Page> result) {
        List<UUID> among = online ? new ArrayList<>() : null;
        if (online) {
            Bukkit.getOnlinePlayers().forEach(p -> among.add(p.getUniqueId()));
        }
        plugin.log().reports(t -> t.page(page, size, newest, among), result);
        if (page == 0) {
            // Ortak MySQL kullanan baska sunucunun raporlari da sayaca girsin
            refresh();
        }
    }

    /** @param who kimlik ya da ad; raporu yoksa sonuc null */
    public void suspect(String who, Consumer<Suspect> result) {
        plugin.log().reports(t -> t.suspect(who), result);
    }

    public Card card(String id) {
        return cards.computeIfAbsent(id, k -> new Card());
    }

    /** Listede gosterilecek inceleyen; yoksa bos. */
    public String by(String id) {
        Card c = cards.get(id);
        return c == null ? "" : c.by;
    }

    // ------------------------------------------------------------------ sonuc

    /** Discord iletisinin yeri degisti. */
    public void placed(Card c, String message) {
        c.message = message;
        storeCards();
    }

    /** Yetkili raporlari ustlendi. */
    public void claim(String who, String by, Consumer<Suspect> result) {
        suspect(who, s -> {
            if (s != null) {
                Card c = card(s.id);
                c.by = flat(by);
                storeCards();
                plugin.discord().report(s, c, false);
            }
            result.accept(s);
        });
    }

    /** Oyuncunun butun raporlarini siler, raporlayanlara haber verir. @param result raporu yoksa null gelir */
    public void close(String who, End end, String by, Consumer<Suspect> result) {
        plugin.log().reports(t -> {
            Suspect s = t.suspect(who);
            if (s != null) {
                t.delete(s.id);
                known.remove(s.id);
            }
            return s;
        }, s -> {
            if (s != null) {
                plugin.log().compactReports(s.count);
                if (end == End.HAKLI || end == End.ASILSIZ) {
                    plugin.log().report(s.name, s.id, flat(by), (end == End.HAKLI ? "Haklı" : "Asılsız") + ", " + s.count + " rapor");
                }
                Card c = cards.remove(s.id);
                storeCards();
                plugin.discord().closed(s, c, end, flat(by));
                Set<String> told = new HashSet<>();
                for (Report r : s.reports) {
                    Player p = told.add(r.reporterId) ? Bukkit.getPlayer(UUID.fromString(r.reporterId)) : null;
                    if (p != null) {
                        plugin.messages().send(p, end.key, "oyuncu", s.name);
                    }
                }
            }
            result.accept(s);
        });
    }

    /** Son raporlardan kisa ozet: menu ve liste satirlari. */
    public static List<Report> latest(Suspect s, int max) {
        return s.reports.subList(0, Math.min(max, s.reports.size()));
    }
}
