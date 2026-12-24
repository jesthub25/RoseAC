package org.jestron.roseac.vanish;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.metadata.FixedMetadataValue;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gizli yetkililer. Izni olmayan oyuncu onlari goremez, listede bulamaz, yazamaz; giris ve cikislari duyurulmaz.
 * Oyundan cikip girince de gizli kalirlar. Dinleyiciler yalniz gizli biri varken kayitlidir.
 */
public final class Vanish {

    static final String SEE = "roseac.vanish.gor";
    static final String USE = "roseac.vanish";
    /** Yaygin gizlilik eklentilerinin ortak isareti; diger eklentiler de buna bakar. */
    private static final String MARK = "vanished";
    private static final String KEY = "gizliler";
    /** Havada cikana bu kadar sure dusme hasari islemez. */
    private static final long LANDING = 20_000L;

    private final RoseAC plugin;
    private final Set<UUID> hidden = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> landing = new ConcurrentHashMap<>();
    /** Son yazisilan kisi: /r ile de ulasilamasin. */
    private final Map<UUID, UUID> partners = new ConcurrentHashMap<>();
    private VanishListener listener;
    private int beats;
    /** Son gecerli ucus ayari. */
    private boolean flying;

    public Vanish(RoseAC plugin) {
        this.plugin = plugin;
        this.flying = plugin.vanishRules().fly;
        for (String s : plugin.state().list(KEY)) {
            try {
                hidden.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
                // Elle bozulmus satir
            }
        }
        listen();
        Sched.timer(plugin, this::beat, 20, 20);
        // Eklenti oyuncular icerideyken yeniden yuklendi
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (is(p)) {
                Sched.player(plugin, p, () -> enter(p));
            }
        }
    }

    private void listen() {
        boolean on = !hidden.isEmpty() || !landing.isEmpty() || plugin.vanishRules().onJoin;
        if (on && listener == null) {
            listener = new VanishListener(plugin, this);
            Bukkit.getPluginManager().registerEvents(listener, plugin);
            listener.optional();
        } else if (!on && listener != null) {
            HandlerList.unregisterAll(listener);
            listener = null;
        }
    }

    /** Ayarlar yenilendi. */
    public void reload() {
        listen();
        if (rules().fly == flying) {
            return;
        }
        // Ucus ayari degisti: o an gizli olanlara da hemen islesin
        flying = rules().fly;
        for (Player p : online()) {
            if (flying) {
                Sched.player(plugin, p, () -> fly(p));
            } else {
                landing.put(p.getUniqueId(), System.currentTimeMillis() + LANDING);
                Sched.player(plugin, p, () -> drop(p));
            }
        }
    }

    VanishRules rules() {
        return plugin.vanishRules();
    }

    // ------------------------------------------------------------------ sorgu

    public boolean is(Player p) {
        return hidden.contains(p.getUniqueId());
    }

    /** Bakan, oyuncunun burada oldugunu bilebilir mi. */
    public boolean sees(CommandSender viewer, Player p) {
        return !is(p) || !(viewer instanceof Player) || viewer.equals(p) || viewer.hasPermission(SEE);
    }

    /** Cevrimici gizliler. */
    public List<String> names() {
        List<String> out = new ArrayList<>();
        for (Player p : online()) {
            out.add(p.getName());
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    List<Player> online() {
        List<Player> out = new ArrayList<>();
        for (UUID id : hidden) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    /** Herkese gosterilen oyuncu sayisi. */
    public int visible(int all) {
        return hidden.isEmpty() ? all : Math.max(0, all - online().size());
    }

    // ------------------------------------------------------------------ acma ve kapama

    /** Oyuncunun durumunu degistirir. @return degisti mi */
    public boolean set(Player p, boolean on) {
        UUID id = p.getUniqueId();
        if (on ? !hidden.add(id) : !hidden.remove(id)) {
            return false;
        }
        store();
        VanishRules r = rules();
        if (on) {
            landing.remove(id);
            listen();
            Sched.player(plugin, p, () -> {
                enter(p);
                calm(p);
            });
        } else {
            landing.put(id, System.currentTimeMillis() + LANDING);
            Sched.player(plugin, p, () -> leave(p));
        }
        if (r.fakeMessages) {
            String text = plugin.messages().text(on ? "vanish.sahte-cikis" : "vanish.sahte-giris", "oyuncu", p.getName());
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (!o.equals(p) && !o.hasPermission(SEE)) {
                    o.sendMessage(text);
                }
            }
        }
        return true;
    }

    private void store() {
        List<String> all = new ArrayList<>();
        hidden.forEach(i -> all.add(i.toString()));
        plugin.state().set(KEY, all.isEmpty() ? null : all);
    }

    /** Gizliligi baslatir; oyuncunun is parcaciginda. */
    private void enter(Player p) {
        mark(p);
        for (Player o : Bukkit.getOnlinePlayers()) {
            show(o, p);
        }
        p.setCollidable(false);
        p.setSleepingIgnored(true);
        fly(p);
    }

    /** Tekneden iner, pesindeki canavarlar vazgecer: bos havaya kosan canavar yerini soyler. */
    private void calm(Player p) {
        if (p.isInsideVehicle()) {
            p.leaveVehicle();
        }
        p.eject();
        double r = Sched.FOLIA ? 16 : 48;
        for (Entity e : p.getNearbyEntities(r, r, r)) {
            if (e instanceof Mob && p.equals(((Mob) e).getTarget())) {
                ((Mob) e).setTarget(null);
            }
        }
    }

    void mark(Player p) {
        p.setMetadata(MARK, new FixedMetadataValue(plugin, true));
    }

    private void leave(Player p) {
        p.removeMetadata(MARK, plugin);
        for (Player o : Bukkit.getOnlinePlayers()) {
            show(o, p);
        }
        p.setCollidable(true);
        p.setSleepingIgnored(false);
        ground(p);
    }

    private static boolean flies(GameMode m) {
        return m == GameMode.CREATIVE || m == GameMode.SPECTATOR;
    }

    /** Ucusu acar ve havalandirir. */
    void fly(Player p) {
        if (rules().fly && !p.getAllowFlight()) {
            p.setAllowFlight(true);
        }
        if (rules().fly && !p.isFlying() && !p.isDead()) {
            p.setFlying(true);
        }
    }

    private void ground(Player p) {
        p.setFallDistance(0);
        if (rules().fly) {
            drop(p);
        }
    }

    private void drop(Player p) {
        p.setFallDistance(0);
        if (!flies(p.getGameMode())) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    /** Gizliyken oyun modu, dunya ya da dogma ucusu kapatabilir. */
    void again(Player p) {
        Sched.later(plugin, () -> Sched.player(plugin, p, () -> {
            if (p.isOnline() && is(p)) {
                p.setCollidable(false);
                p.setSleepingIgnored(true);
                fly(p);
            }
        }), 2);
    }

    /** Bakan ile oyuncu arasindaki gorunurlugu olmasi gerekene getirir. */
    private void show(Player viewer, Player p) {
        if (viewer.equals(p)) {
            return;
        }
        Sched.player(plugin, viewer, () -> {
            if (sees(viewer, p)) {
                viewer.showPlayer(plugin, p);
            } else {
                viewer.hidePlayer(plugin, p);
            }
        });
    }

    // ------------------------------------------------------------------ giris ve cikis

    /** Giris olayinin basinda: kimseye haber gitmeden once gizlenir. @return gizli mi girdi */
    boolean join(Player p) {
        for (Player v : online()) {
            // Kendi is parcacigindayiz: liste gonderilmeden once
            if (!v.equals(p) && !sees(p, v)) {
                p.hidePlayer(plugin, v);
            }
        }
        if (is(p) && !p.hasPermission(USE)) {
            hidden.remove(p.getUniqueId());
            store();
            p.removeMetadata(MARK, plugin);
            return false;
        }
        if (!is(p)) {
            if (!rules().onJoin || !p.hasPermission(USE)) {
                return false;
            }
            hidden.add(p.getUniqueId());
            store();
        }
        enter(p);
        again(p);
        Sched.later(plugin, () -> {
            if (p.isOnline() && is(p)) {
                plugin.messages().send(p, "vanish.gizli-girdin");
            }
        }, 20);
        return true;
    }

    void quit(Player p) {
        landing.remove(p.getUniqueId());
        partners.remove(p.getUniqueId());
        partners.values().removeIf(p.getUniqueId()::equals);
    }

    // ------------------------------------------------------------------ yazisma

    /** Kim kiminle yazisti; {@code /r} icin. */
    public void talked(Player from, String line) {
        String label = Masking.label(line);
        if (!VanishListener.WHISPERS.contains(label)) {
            return;
        }
        Player to = Bukkit.getPlayerExact(Masking.target(line));
        if (to != null && !to.equals(from)) {
            partners.put(from.getUniqueId(), to.getUniqueId());
            partners.put(to.getUniqueId(), from.getUniqueId());
        }
    }

    /** Son yazistigi kisi artik gizli ve gormeye izni yok. */
    boolean lost(Player p) {
        UUID id = partners.get(p.getUniqueId());
        Player to = id == null ? null : Bukkit.getPlayer(id);
        return to != null && !sees(p, to);
    }

    // ------------------------------------------------------------------ duzenli is

    boolean landing(Player p) {
        Long until = landing.get(p.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    private void beat() {
        if (hidden.isEmpty() && landing.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Long> e : landing.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            // Cikista verilen koruma yere inince biter
            if (p == null || e.getValue() < now || e.getValue() < now + LANDING - 1500 && grounded(p)) {
                landing.remove(e.getKey(), e.getValue());
            }
        }
        listen();
        List<Player> all = online();
        if (all.isEmpty()) {
            return;
        }
        boolean check = ++beats % 2 == 0;
        for (Player p : all) {
            if (rules().reminder && plugin.controls().by(p) == null) {
                p.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(plugin.messages().text("vanish.hatirlatma")));
            }
            if (!check) {
                continue;
            }
            // Izni sonradan verilen ya da alinan oyuncular
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (!o.equals(p) && o.canSee(p) != sees(o, p)) {
                    show(o, p);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean grounded(Player p) {
        return p.isOnGround();
    }

    /** Eklenti kapaniyor. Sunucu acik kalacaksa kimse gorunmez kalmasin; gizliler listede durdugu icin sonra yeniden gizlenir. */
    public void close() {
        if (Compat.stopping()) {
            return;
        }
        Set<Player> all = new HashSet<>(online());
        for (Player p : all) {
            try {
                p.removeMetadata(MARK, plugin);
                for (Player o : Bukkit.getOnlinePlayers()) {
                    if (!o.equals(p)) {
                        o.showPlayer(plugin, p);
                    }
                }
                p.setCollidable(true);
                p.setSleepingIgnored(false);
            } catch (RuntimeException ignored) {
                // Folia kapanisinda baska bolgenin oyuncusu; eklenti artik olay cagiramaz
            }
        }
    }
}
