package org.jestron.roseac.violation;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.LimitRules;
import org.jestron.roseac.config.LimitRules.Group;
import org.jestron.roseac.config.LimitRules.Kind;
import org.jestron.roseac.config.LimitRules.Rule;
import org.jestron.roseac.config.Punishments;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Yetkilinin belli surede yapabilecegi ban, mute, atma ve af sayisi. Kayit durum.yml'de durur: yeniden baslatmak siniri sifirlamaz. */
public final class Limits {

    public static final String EXEMPT = "roseac.sinir.muaf";
    private static final String KEY = "sinir";
    /** Ayni yetkili icin yoneticilere bu kadar arayla haber verilir. */
    private static final long QUIET = 600_000L;

    static final class Use {
        final Kind kind;
        final long time;
        final String id;
        final String target;
        final String name;

        Use(Kind kind, long time, String id, String target, String name) {
            this.kind = kind;
            this.time = time;
            this.id = id;
            this.target = target;
            this.name = name;
        }

        /** Ad sonda: icinde ayrac olabilir. */
        String line() {
            return kind.key() + "|" + time + "|" + id + "|" + target.replace("|", "") + "|" + name;
        }

        static Use of(String line) {
            String[] p = line.split("\\|", 5);
            try {
                return p.length < 5 ? null : new Use(Kind.valueOf(p[0].toUpperCase(java.util.Locale.ENGLISH)), Long.parseLong(p[1]), p[2], p[3], p[4]);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    private final RoseAC plugin;
    private final List<Use> uses = new ArrayList<>();
    private final Map<String, Long> told = new HashMap<>();

    public Limits(RoseAC plugin) {
        this.plugin = plugin;
        for (String s : plugin.state().list(KEY)) {
            Use u = Use.of(s);
            if (u != null) {
                uses.add(u);
            }
        }
    }

    private static Player online(String id) {
        return id.length() == 36 ? Bukkit.getPlayer(UUID.fromString(id)) : null;
    }

    private static boolean exempt(Staff.Actor by) {
        if (by.id.isEmpty()) {
            return true;
        }
        Player p = online(by.id);
        // Discord'dan yapan: eslenmis hesabi OP ise de takilmaz
        return by.master || p != null && p.hasPermission(EXEMPT) || by.id.length() == 36 && Bukkit.getOfflinePlayer(UUID.fromString(by.id)).isOp();
    }

    private Group group(Staff.Actor by) {
        Player p = online(by.id);
        for (Group g : plugin.limitRules().groups) {
            if (p != null && p.hasPermission("roseac.sinir." + g.name) || by.roles.stream().anyMatch(g.roles::contains)) {
                return g;
            }
        }
        return plugin.limitRules().base;
    }

    /** @return sinir dolmadiysa null; doluysa yeniden yapabilecegi an. Hic izin yoksa Long.MAX_VALUE */
    static Long until(List<Long> times, Rule r, long now) {
        int n = 0;
        long first = Long.MAX_VALUE;
        // En yeni r.count kaydin en eskisi dusunce yer acilir
        for (int i = times.size() - 1; i >= 0 && n < r.count; i--) {
            if (times.get(i) > now - r.span) {
                n++;
                first = Math.min(first, times.get(i));
            }
        }
        return n < r.count ? null : r.count == 0 ? Long.valueOf(Long.MAX_VALUE) : Long.valueOf(first + r.span);
    }

    private List<Long> times(String id, Kind k) {
        List<Long> out = new ArrayList<>();
        for (Use u : uses) {
            if (u.kind == k && u.id.equals(id)) {
                out.add(u.time);
            }
        }
        return out;
    }

    /**
     * Islemden once sorulur.
     *
     * @param ms ceza suresi; 0 = suresiz, -1 = suresi yok
     * @return yapabilirse null; degilse yetkiliye soylenecek yazi
     */
    synchronized String check(Staff.Actor by, Kind k, long ms) {
        if (!plugin.limitRules().active || exempt(by)) {
            return null;
        }
        Group g = group(by);
        String word = plugin.messages().plain("sinir." + k.key());
        long longest = g.longest(k), now = System.currentTimeMillis();
        if (longest > 0 && ms >= 0 && (ms == 0 || ms > longest)) {
            return plugin.messages().text("sinir.uzun", "islem", word, "sure", Punishments.format(longest));
        }
        List<Long> times = times(by.id, k);
        for (Rule r : g.of(k)) {
            Long at = until(times, r, now);
            if (at == null) {
                continue;
            }
            if (r.count == 0) {
                return plugin.messages().text("sinir.hic", "islem", word);
            }
            tell(by, k, r, word, now);
            return plugin.messages().text("sinir.doldu", "adet", r.count, "islem", word, "sure", Punishments.format(r.span), "kalan", Punishments.format(Math.max(60_000L, at - now + 59_999L)));
        }
        return null;
    }

    private void tell(Staff.Actor by, Kind k, Rule r, String word, long now) {
        told.values().removeIf(t -> t < now - QUIET);
        if (told.putIfAbsent(by.id + k, now) != null) {
            return;
        }
        List<String> last = new ArrayList<>();
        for (int i = uses.size() - 1; i >= 0 && last.size() < 10; i--) {
            if (uses.get(i).id.equals(by.id) && uses.get(i).kind == k) {
                last.add(uses.get(i).target);
            }
        }
        Object[] args = {"yetkili", by.name, "adet", r.count, "islem", word, "sure", Punishments.format(r.span), "oyuncular", String.join(", ", last)};
        String text = plugin.messages().text("sinir.haber", args);
        plugin.getLogger().warning(plugin.messages().plain("sinir.haber", args));
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/yetkilikontrol " + by.name));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission(EXEMPT)) {
                p.spigot().sendMessage(c);
            }
        }
        plugin.discord().limit(by.name, word, r.count, Punishments.format(r.span), last);
    }

    /** Islem yapildi. */
    synchronized void note(Staff.Actor by, Kind k, String target) {
        if (!plugin.limitRules().active || exempt(by)) {
            return;
        }
        long now = System.currentTimeMillis();
        uses.removeIf(u -> u.time < now - LimitRules.OLDEST);
        uses.add(new Use(k, now, by.id, target, by.name));
        save();
    }

    private void save() {
        List<String> out = new ArrayList<>();
        for (Use u : uses) {
            out.add(u.line());
        }
        plugin.state().set(KEY, out.isEmpty() ? null : out);
    }

    /** @return sifirlanan islem sayisi */
    public synchronized int reset(String name) {
        int n = uses.size();
        List<String> ids = new ArrayList<>();
        for (Use u : uses) {
            if (u.name.equalsIgnoreCase(name)) {
                ids.add(u.id);
            }
        }
        uses.removeIf(u -> ids.contains(u.id));
        told.keySet().removeIf(k -> ids.stream().anyMatch(k::startsWith));
        if (n != uses.size()) {
            save();
        }
        return n - uses.size();
    }

    /** "ban 3/10, mute 0/20" gibi; en kisa sureli sinira gore. Hic sayilan islemi yoksa bos. */
    public synchronized String usage(String name) {
        LimitRules rules = plugin.limitRules();
        Use last = null;
        for (Use u : uses) {
            last = u.name.equalsIgnoreCase(name) ? u : last;
        }
        if (!rules.active || last == null) {
            return "";
        }
        Player p = online(last.id);
        Group g = rules.base;
        for (Group x : rules.groups) {
            if (p != null && p.hasPermission("roseac.sinir." + x.name)) {
                g = x;
                break;
            }
        }
        long now = System.currentTimeMillis();
        List<String> out = new ArrayList<>();
        for (Kind k : Kind.values()) {
            List<Long> times = times(last.id, k);
            for (Rule r : g.of(k)) {
                long n = times.stream().filter(t -> t > now - r.span).count();
                if (n > 0) {
                    out.add(plugin.messages().plain("sinir." + k.key()) + " " + n + "/" + r.count + " (" + Punishments.format(r.span) + ")");
                }
            }
        }
        return String.join(", ", out);
    }
}
