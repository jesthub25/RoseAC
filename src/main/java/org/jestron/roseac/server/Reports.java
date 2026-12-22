package org.jestron.roseac.server;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.data.PlayerData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Oyuncu raporlari: /rapor, yetkili listesi ve Discord kartlari ayni kaydi kullanir. */
public final class Reports {

    /** Raporun durumu. */
    public enum Stage { ACIK, INCELENIYOR, HAKLI, ASILSIZ }

    /** Tek rapor. */
    public static final class Report {
        public int id;
        public long time;
        public String reporter;
        public String reporterId;
        public String target;
        public String reason;
        /** Rapor anindaki yer ve ihlal ozeti. */
        public String place;
        public String facts;
        public volatile Stage stage = Stage.ACIK;
        public volatile String by = "";
        /** Discord iletisi: kanal/ileti. */
        public volatile String message = "";

        public boolean open() {
            return stage == Stage.ACIK || stage == Stage.INCELENIYOR;
        }
    }

    private static final int KEEP = 60;

    private final RoseAC plugin;
    private final Map<Integer, Report> all = new LinkedHashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();
    private int next = 1;

    public Reports(RoseAC plugin) {
        this.plugin = plugin;
        for (String line : plugin.state().list("raporlar")) {
            String[] p = line.split("\\|", -1);
            if (p.length != 11) {
                continue;
            }
            try {
                Report r = new Report();
                r.id = Integer.parseInt(p[0]);
                r.time = Long.parseLong(p[1]);
                r.stage = Stage.valueOf(p[2]);
                r.reporter = p[3];
                r.reporterId = p[4];
                r.target = p[5];
                r.by = p[6];
                r.message = p[7];
                r.place = p[8];
                r.facts = p[9];
                r.reason = p[10];
                all.put(r.id, r);
                next = Math.max(next, r.id + 1);
            } catch (IllegalArgumentException ignored) {
                // Elle bozulmus satir
            }
        }
    }

    private static String flat(String s) {
        return s.replace('|', '/').replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
    }

    private void store() {
        List<String> out = new ArrayList<>();
        for (Report r : all.values()) {
            out.add(String.join("|", String.valueOf(r.id), String.valueOf(r.time), r.stage.name(), r.reporter, r.reporterId, r.target, flat(r.by), r.message,
                    flat(r.place), flat(r.facts), flat(r.reason)));
        }
        plugin.state().set("raporlar", out);
    }

    /** @return kac saniye daha beklemeli; 0 ise raporlayabilir */
    public int wait(Player p) {
        synchronized (all) {
            Long t = last.get(p.getUniqueId());
            long rest = t == null ? 0 : t + plugin.settings().reportWait * 1000L - System.currentTimeMillis();
            return rest <= 0 ? 0 : (int) Math.ceil(rest / 1000.0);
        }
    }

    public Report add(Player by, Player target, String reason) {
        Report r = new Report();
        PlayerData d = plugin.data(target);
        Location l = target.getLocation();
        r.time = System.currentTimeMillis();
        r.reporter = by.getName();
        r.reporterId = by.getUniqueId().toString();
        r.target = target.getName();
        r.reason = flat(reason.length() > 200 ? reason.substring(0, 200) : reason);
        r.place = (l.getWorld() == null ? "?" : l.getWorld().getName()) + " " + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ();
        r.facts = d == null ? "" : String.format(Locale.ROOT, "VL %.1f, ping %d ms, CPS %d", d.totalVl(), d.ping(), d.combat.cps());
        synchronized (all) {
            r.id = next++;
            all.put(r.id, r);
            last.put(by.getUniqueId(), r.time);
            last.values().removeIf(t -> r.time - t > 3_600_000L);
            // Kapanan eskiler gider, acik rapor hic silinmez
            for (Integer id : new ArrayList<>(all.keySet())) {
                if (all.size() <= KEEP) {
                    break;
                }
                if (!all.get(id).open()) {
                    all.remove(id);
                }
            }
            store();
        }
        plugin.discord().report(r);
        return r;
    }

    public Report get(int id) {
        synchronized (all) {
            return all.get(id);
        }
    }

    public List<Report> open() {
        List<Report> out = new ArrayList<>();
        synchronized (all) {
            for (Report r : all.values()) {
                if (r.open()) {
                    out.add(r);
                }
            }
        }
        return out;
    }

    /** Discord iletisinin yeri degisti. */
    public void placed(Report r, String message) {
        synchronized (all) {
            r.message = message;
            store();
        }
    }

    /** @return degisti mi; kapanmis rapor yeniden acilmaz */
    public boolean move(Report r, Stage stage, String by) {
        synchronized (all) {
            if (!r.open()) {
                return false;
            }
            r.stage = stage;
            r.by = by;
            store();
        }
        plugin.discord().report(r);
        if (!r.open()) {
            Player p = Bukkit.getPlayer(UUID.fromString(r.reporterId));
            if (p != null) {
                plugin.messages().send(p, stage == Stage.HAKLI ? "rapor.sonuc-hakli" : "rapor.sonuc-asilsiz", "oyuncu", r.target);
            }
        }
        return true;
    }
}
