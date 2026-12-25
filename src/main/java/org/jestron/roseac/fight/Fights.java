package org.jestron.roseac.fight;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.api.RoseCombatEvent;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.FightRules;
import org.jestron.roseac.config.FightRules.Show;
import org.jestron.roseac.data.PlayerData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Savas (combat log). Herkesin her rakibiyle ayri suresi vardir: rakibi olen ya da cikan, baska rakibi yoksa beklemez.
 * Suren savas yokken olaylar tek bir bos harita bakisiyla biter.
 */
public final class Fights {

    public static final String PERMISSION = "roseac.savas";
    static final String EXEMPT = "roseac.savas.muaf";
    /** Sure bu kadar tazeyken gelen vurus yeniden hesaplanmaz. */
    private static final long FRESH = 250;
    private static final long LANDING = 20_000L;

    private static final class Foe {
        final String name;
        volatile long until;

        Foe(String name) {
            this.name = name;
        }
    }

    private static final class Tag {
        final UUID id;
        final String name;
        final Map<UUID, Foe> foes = new ConcurrentHashMap<>();
        volatile boolean started;
        volatile BossBar bar;
        volatile long told;

        Tag(UUID id, String name) {
            this.id = id;
            this.name = name;
        }

        long until() {
            long out = 0;
            for (Foe f : foes.values()) {
                out = Math.max(out, f.until);
            }
            return out;
        }

        /** Suresi bitmemis rakipler, en son dovusulen basta. */
        List<Map.Entry<UUID, Foe>> rivals(long now) {
            List<Map.Entry<UUID, Foe>> out = new ArrayList<>(foes.entrySet());
            out.removeIf(e -> e.getValue().until <= now);
            out.sort((a, b) -> Long.compare(b.getValue().until, a.getValue().until));
            return out;
        }
    }

    /** Listelemek icin anlik goruntu. */
    public static final class View {
        public final String name;
        /** Saniye. */
        public final int left;
        public final String rivals;

        View(String name, int left, String rivals) {
            this.name = name;
            this.left = left;
            this.rivals = rivals;
        }
    }

    private final RoseAC plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    /** Ucusu kapatilinca dusenler. */
    private final Map<UUID, Long> landing = new ConcurrentHashMap<>();
    /** Bu tikte atilan -> kendi sucu olmadan mi. */
    private final Map<UUID, Boolean> kicked = new ConcurrentHashMap<>();
    private final Map<UUID, String> dying = new ConcurrentHashMap<>();
    private final ClanBond clan;
    private final ZoneBond zone;
    private final List<ArenaBond> arenas = new ArrayList<>();
    private BorderListener border;

    public Fights(RoseAC plugin) {
        this.plugin = plugin;
        clan = new ClanBond(plugin.getLogger());
        zone = new ZoneBond(plugin.getLogger());
        arenas.add(new ArenaBond("1v1Arena", "getMatchManager", "isInActiveMatch", false, plugin.getLogger()));
        arenas.add(new ArenaBond("DuelSira", "getDuelManager", "isInDuel", true, plugin.getLogger()));
        arenas.add(new ArenaBond("Event", "manager", "participant", false, plugin.getLogger()));
        Bukkit.getPluginManager().registerEvents(new FightListener(plugin, this), plugin);
        Bukkit.getPluginManager().registerEvents(new DropListener(plugin), plugin);
        Sched.timer(plugin, this::tick, 20, 20);
    }

    FightRules rules() {
        return plugin.fightRules();
    }

    private String text(String key, Object... args) {
        return plugin.messages().text("savas." + key, args);
    }

    // ------------------------------------------------------------------ sorgu

    /** Savasta mi; baska eklentiler de sorabilir. */
    public boolean in(UUID player) {
        Tag t = tags.isEmpty() ? null : tags.get(player);
        return t != null && t.until() > System.currentTimeMillis();
    }

    boolean idle() {
        return tags.isEmpty();
    }

    /** @return savasta degilse null */
    public View of(UUID player) {
        Tag t = tags.get(player);
        return t == null ? null : view(t, System.currentTimeMillis());
    }

    private static View view(Tag t, long now) {
        List<String> names = new ArrayList<>();
        for (Map.Entry<UUID, Foe> e : t.rivals(now)) {
            names.add(e.getValue().name);
        }
        return names.isEmpty() ? null : new View(t.name, seconds(t.until() - now), String.join(", ", names));
    }

    static int seconds(long ms) {
        return (int) Math.max(0, (ms + 999) / 1000);
    }

    /** Suresi cok olandan aza. */
    public List<View> list() {
        long now = System.currentTimeMillis();
        List<View> out = new ArrayList<>();
        for (Tag t : tags.values()) {
            View v = view(t, now);
            if (v != null) {
                out.add(v);
            }
        }
        out.sort((a, b) -> a.left != b.left ? b.left - a.left : a.name.compareToIgnoreCase(b.name));
        return out;
    }

    /** Savasa girebilir mi; girmisse savasi surer mi. */
    private boolean fit(Player p) {
        FightRules r = rules();
        GameMode m = p.getGameMode();
        if (!r.active || m != GameMode.SURVIVAL && m != GameMode.ADVENTURE || p.hasMetadata("NPC") || !r.worlds.isEmpty() && r.worlds.contains(p.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return false;
        }
        PlayerData d = plugin.data(p);
        // NPC'ler cevrimici listesinde yoktur; baglantisi izlenemeyen gercek oyuncu savastan muaf olmasin
        if ((d == null ? !p.equals(Bukkit.getPlayer(p.getUniqueId())) : d.frozen) || plugin.vanish().is(p) || plugin.controls().of(p.getUniqueId()) != null || p.hasPermission(EXEMPT)) {
            return false;
        }
        if (r.arenas) {
            for (ArenaBond a : arenas) {
                if (a.has(p)) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ baslama

    /** Gecerli bir vurus; korumali bolge, klan eklentisi ya da baska biri iptal etmemis. */
    void hit(Player by, Player to) {
        FightRules r = rules();
        UUID a = by.getUniqueId(), b = to.getUniqueId();
        if (!r.active || a.equals(b)) {
            return;
        }
        long now = System.currentTimeMillis(), until = now + r.span;
        long mine = left(a, b), theirs = left(b, a);
        if (mine > until - FRESH && theirs > until - FRESH || !fit(by) || !fit(to) || r.clans && clan.friends(a, b)) {
            return;
        }
        if (mine <= now || theirs <= now) {
            RoseCombatEvent e = new RoseCombatEvent(by, to);
            Bukkit.getPluginManager().callEvent(e);
            if (e.isCancelled()) {
                return;
            }
        }
        put(by, to, until);
        put(to, by, until);
    }

    private long left(UUID of, UUID with) {
        Tag t = tags.get(of);
        Foe f = t == null ? null : t.foes.get(with);
        return f == null ? 0 : f.until;
    }

    private void put(Player p, Player foe, long until) {
        Tag t = tags.computeIfAbsent(p.getUniqueId(), k -> new Tag(k, p.getName()));
        t.foes.computeIfAbsent(foe.getUniqueId(), k -> new Foe(foe.getName())).until = until;
        if (t.started) {
            return;
        }
        t.started = true;
        watchBorder();
        Sched.player(plugin, p, () -> {
            plugin.messages().send(p, rules().kill ? "savas.girdin" : "savas.girdin-sag", "oyuncu", foe.getName(), "sure", rules().span / 1000);
            ground(p);
            show(t, p);
        });
    }

    /** Savasa ucarak girilmez; dusen hasar almaz. */
    private void ground(Player p) {
        if (!rules().groundFlight || !p.getAllowFlight()) {
            return;
        }
        if (p.isFlying()) {
            landing.put(p.getUniqueId(), System.currentTimeMillis() + LANDING);
            p.setFlying(false);
        }
        p.setAllowFlight(false);
        plugin.messages().send(p, "savas.ucus-kapandi");
    }

    /** Ucusu kapandigi icin dusuyor: bu dusus hasar vermez. */
    boolean softens(Player p) {
        Long until = landing.isEmpty() ? null : landing.remove(p.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ surme

    private void tick() {
        long now = System.currentTimeMillis();
        if (!landing.isEmpty()) {
            landing.values().removeIf(x -> x < now);
        }
        for (Tag t : tags.values()) {
            Player p = Bukkit.getPlayer(t.id);
            if (p == null) {
                drop(t);
                continue;
            }
            Sched.player(plugin, p, () -> {
                if (tags.get(t.id) != t) {
                    return;
                }
                t.foes.values().removeIf(f -> f.until <= System.currentTimeMillis());
                if (t.foes.isEmpty() || !fit(p)) {
                    end(t);
                } else {
                    show(t, p);
                }
            });
        }
    }

    private void show(Tag t, Player p) {
        Show how = rules().show;
        View v = how == Show.YOK ? null : view(t, System.currentTimeMillis());
        BossBar bar = t.bar;
        if (v == null || how != Show.CUBUK) {
            if (bar != null) {
                bar.removeAll();
                t.bar = null;
            }
            if (v != null && plugin.controls().by(p) == null) {
                p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(text("gosterge", "sure", v.left, "rakip", v.rivals)));
            }
            return;
        }
        if (bar == null) {
            t.bar = bar = Bukkit.createBossBar("", BarColor.RED, BarStyle.SOLID);
            bar.addPlayer(p);
        }
        bar.setTitle(text("gosterge", "sure", v.left, "rakip", v.rivals));
        bar.setProgress(Math.max(0, Math.min(1, v.left * 1000.0 / rules().span)));
    }

    // ------------------------------------------------------------------ bitis

    /** Haber vermeden siler. */
    private void drop(Tag t) {
        tags.remove(t.id, t);
        BossBar bar = t.bar;
        if (bar != null) {
            bar.removeAll();
            t.bar = null;
        }
    }

    private void end(Tag t) {
        if (tags.get(t.id) != t) {
            return;
        }
        drop(t);
        Player p = Bukkit.getPlayer(t.id);
        if (p != null) {
            plugin.messages().send(p, "savas.bitti");
        }
    }

    /** Rakiplerinin listesinden de siler; baska rakibi kalmayanin savasi biter. */
    private void release(Tag gone) {
        long now = System.currentTimeMillis();
        for (UUID id : gone.foes.keySet()) {
            Tag o = tags.get(id);
            if (o != null && o.foes.remove(gone.id) != null && o.until() <= now) {
                end(o);
            }
        }
    }

    void died(Player p) {
        Tag t = tags.get(p.getUniqueId());
        landing.remove(p.getUniqueId());
        if (t == null) {
            return;
        }
        drop(t);
        if (rules().endOnKill) {
            release(t);
        }
    }

    /** Oyuncu savastan cikarilir: hile kontrolune alindi ya da yetkili bitirdi. @return savasta miydi */
    public boolean stop(UUID player) {
        Tag t = tags.get(player);
        if (t == null) {
            return false;
        }
        boolean was = in(player);
        end(t);
        release(t);
        return was;
    }

    /** @return cikarilan oyuncu sayisi */
    public int stopAll() {
        // Birini cikarmak rakibininkini de bitirir: once sayilir
        int n = list().size();
        for (UUID id : new ArrayList<>(tags.keySet())) {
            stop(id);
        }
        return n;
    }

    // ------------------------------------------------------------------ kacma

    void kicked(Player p, boolean innocent) {
        if (!tags.isEmpty() && tags.containsKey(p.getUniqueId())) {
            kicked.put(p.getUniqueId(), innocent);
        }
    }

    void quit(Player p) {
        UUID id = p.getUniqueId();
        landing.remove(id);
        Boolean innocent = kicked.remove(id);
        Tag t = tags.get(id);
        if (t == null) {
            return;
        }
        long now = System.currentTimeMillis();
        List<Map.Entry<UUID, Foe>> rivals = t.rivals(now);
        FightRules r = rules();
        boolean fled = !rivals.isEmpty() && !p.isDead() && !Compat.stopping() && fit(p) && (innocent == null || !innocent || r.killKicked);
        drop(t);
        if (fled) {
            fled(p, rivals);
        }
        release(t);
    }

    private void fled(Player p, List<Map.Entry<UUID, Foe>> rivals) {
        FightRules r = rules();
        UUID id = p.getUniqueId();
        String name = p.getName(), foe = rivals.get(0).getValue().name;
        Location at = p.getLocation();
        String where = (at.getWorld() == null ? "?" : at.getWorld().getName()) + " " + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ();
        String told = text(r.kill ? "kacti" : "kacti-sag", "oyuncu", name, "rakip", foe);
        if (r.kill) {
            for (Map.Entry<UUID, Foe> e : rivals) {
                Player k = Bukkit.getPlayer(e.getKey());
                if (k != null) {
                    Compat.killer(p, k);
                    break;
                }
            }
            dying.put(id, name);
            try {
                p.setHealth(0);
            } catch (RuntimeException e) {
                plugin.error(e);
            } finally {
                dying.remove(id);
            }
        }
        if (r.announce) {
            Compat.broadcast(told);
            plugin.discord().system(p, plugin.messages().plain(r.kill ? "savas.kacti" : "savas.kacti-sag", "oyuncu", name, "rakip", foe));
        } else {
            for (Map.Entry<UUID, Foe> e : rivals) {
                Player k = Bukkit.getPlayer(e.getKey());
                if (k != null) {
                    plugin.messages().send(k, "savas.kacti-rakip", "oyuncu", name);
                }
            }
        }
        plugin.log().fled(name, id.toString(), foe, plugin.messages().plain(r.kill ? "savas.sicil" : "savas.sicil-sag", "rakip", foe), where);
        plugin.log().flights(id.toString(), System.currentTimeMillis() - r.memory, count -> {
            int n = Math.max(1, count);
            if (r.discord) {
                plugin.discord().fled(name, id.toString(), foe, where, n, r.memory, r.kill);
            }
            List<String> lines = new ArrayList<>(r.commands);
            lines.addAll(r.repeats.getOrDefault(n, Collections.emptyList()));
            for (String c : lines) {
                String line = c.trim().replaceFirst("^/", "").replace("{oyuncu}", name).replace("{rakip}", foe).replace("{adet}", String.valueOf(n));
                if (!line.isEmpty()) {
                    Sched.later(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line), 1);
                }
            }
        });
    }

    /** Savastan kactigi icin oldurulen; olum iletisi yerine bizimki yazilir. */
    boolean executing(Player p) {
        return !dying.isEmpty() && dying.containsKey(p.getUniqueId());
    }

    // ------------------------------------------------------------------ yasaklar

    /** Yasagi hatirlatir; ayni yazi ust uste gitmez. */
    void refuse(Player p, String key) {
        Tag t = tags.get(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (t != null && now - t.told > 1500) {
            t.told = now;
            plugin.messages().send(p, "savas." + key, "sure", seconds(t.until() - now));
        }
    }

    boolean enters(Location from, Location to) {
        return !rules().safeZone && zone.safe(to) && !zone.safe(from);
    }

    /** Hareket dinleyicisi yalniz WorldGuard varsa ve ilk savas baslayinca kaydolur. */
    private synchronized void watchBorder() {
        if (border == null && !rules().safeZone && zone.on() != null) {
            border = new BorderListener(this);
            Bukkit.getPluginManager().registerEvents(border, plugin);
        }
    }

    public synchronized void reload() {
        if (border != null && rules().safeZone) {
            HandlerList.unregisterAll(border);
            border = null;
        }
        if (!rules().active) {
            stopAll();
        }
    }

    public void close() {
        for (Tag t : tags.values()) {
            drop(t);
        }
    }
}
