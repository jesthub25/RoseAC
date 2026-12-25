package org.jestron.roseac.control;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.command.CommandSender;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.control.Session.Stage;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.Staff;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Hile kontrolu (SS): oyuncu kontrol alanina cekilir, AnyDesk kodunu suresinde gonderir, yetkili yasaklar ya da /temiz ile birakir.
 * Durum yalnizca ana (Folia'da genel) is parcaciginda degisir; oyuncuya dokunan isler onun is parcaciginda yapilir.
 */
public final class Controls {

    /** Kontrol nasil bitti. */
    private enum End {
        TEMIZ("temiz"), HILE("hile"), GELMEME("gelmeme"), ITIRAF("itiraf"), KACMA("kacma"),
        /** Baska bir komut ya da eklenti yasakladi. */
        BASKA("baska"), IPTAL("iptal");

        final String key;

        End(String key) {
            this.key = key;
        }
    }

    private final RoseAC plugin;
    private final Areas areas;
    private final Map<UUID, Session> players = new ConcurrentHashMap<>();
    private final Map<UUID, Session> staff = new ConcurrentHashMap<>();
    /** Alana girmis, henuz cikarilmamis oyuncular: sunucu cokerse girince cikarilirlar. */
    private final Set<UUID> inside = ConcurrentHashMap.newKeySet();
    private ControlListener listener;

    public Controls(RoseAC plugin) {
        this.plugin = plugin;
        this.areas = new Areas(new File(plugin.getDataFolder(), "kontrol-alanlari.yml"), plugin.getLogger());
        for (String id : plugin.state().list("kontrol-icerde")) {
            try {
                inside.add(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
                // Elle bozulmus satir
            }
        }
        Sched.timer(plugin, this::tick, 20, 20);
        for (Player p : Bukkit.getOnlinePlayers()) {
            join(p);
        }
        plugin.log().background(this::prune);
    }

    private Rules rules() {
        return plugin.rules();
    }

    public Areas areas() {
        return areas;
    }

    private String text(String key, Object... args) {
        return plugin.messages().text("kontrol." + key, args);
    }

    private void say(CommandSender to, String key, Object... args) {
        if (to != null) {
            plugin.messages().send(to, "kontrol." + key, args);
        }
    }

    private void say(Caller to, String key, Object... args) {
        to.say(plugin, "kontrol." + key, args);
    }

    private static Player officer(Session s) {
        UUID id = s.staff;
        return id == null ? null : Bukkit.getPlayer(id);
    }

    /** Kontrolu yapana: oyundaysa sohbetine, Discord'daysa kanala etiketiyle. */
    private void notify(Session s, String key, Object... args) {
        if (s.remote != null) {
            plugin.discord().controlPing(s, plugin.messages().plain("kontrol." + key, args), false);
        } else {
            say(officer(s), key, args);
        }
    }

    /** Discord'daki kart yenilenir. */
    private void changed(Session s) {
        plugin.discord().control(s, false);
        show(s);
    }

    /** Durumu degistiren her is buradan gecer. */
    private void game(Runnable r) {
        if (!Sched.FOLIA && Bukkit.isPrimaryThread()) {
            r.run();
        } else {
            Sched.later(plugin, r, 1);
        }
    }

    private boolean live(Session s) {
        return players.get(s.player) == s;
    }

    /** Olaylar yalnizca kontrol varken dinlenir: kontrol yokken sunucuya hicbir yuku olmaz. */
    private void listen(boolean on) {
        if (on && listener == null) {
            listener = new ControlListener(plugin, this);
            Bukkit.getPluginManager().registerEvents(listener, plugin);
        } else if (!on && listener != null) {
            HandlerList.unregisterAll(listener);
            listener = null;
        }
    }

    /** Yetkililerin son 30 gunde yaptigi kontroller. */
    public void statistics(CommandSender to) {
        plugin.log().controllers(System.currentTimeMillis() - 30 * 86_400_000L, all -> {
            say(to, all.isEmpty() ? "istatistik-bos" : "istatistik");
            all.forEach((name, n) -> say(to, "istatistik-satir", "yetkili", name, "adet", n[0], "temiz", n[1], "yasak", n[0] - n[1]));
        });
    }

    // ------------------------------------------------------------------ alanlar

    /** @param staffAt null olan nokta degismez. @return kaydedildi mi */
    public boolean set(Caller by, String name, Location playerAt, Location staffAt) {
        areas.put(name, playerAt == null ? null : Point.of(playerAt), staffAt == null ? null : Point.of(staffAt));
        return stored(by);
    }

    /** @param at null: silinir, yeniden HubThat kullanilir */
    public boolean exit(Caller by, Location at) {
        areas.exit(at == null ? null : Point.of(at));
        return stored(by);
    }

    public boolean remove(Caller by, String name) {
        areas.remove(name);
        return stored(by);
    }

    /** @return yeri belli ve dunyasi yuklu mu */
    public boolean visit(Player p, Areas.Area a) {
        Location to = a.player == null && a.staff == null ? null : a.staffPlace().location();
        if (to != null) {
            Compat.teleport(p, to);
        }
        return to != null;
    }

    /** Kontrol bitince gidilecek yer, yazi olarak. */
    public String exitText() {
        Point own = areas.exit();
        Plugin hub = own != null ? null : Bukkit.getPluginManager().getPlugin("HubThat");
        List<Point> found = hub == null ? new ArrayList<>() : Areas.hubThat(hub.getDataFolder(), "", rules().hubFirst);
        return own != null ? own.text() : !found.isEmpty() ? "HubThat, " + found.get(0).text() : "dünyanın doğma noktası" + (hub == null ? "" : " (HubThat'te spawn ayarlı değil)");
    }

    private boolean stored(Caller by) {
        try {
            areas.save();
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Kontrol alanı kaydedilemedi: " + e.getMessage());
            by.say(plugin, "komut.hata");
            return false;
        }
    }

    // ------------------------------------------------------------------ sorgular

    public Collection<Session> active() {
        return new ArrayList<>(players.values());
    }

    /** Kontrol edilen oyuncunun kontrolu; yoksa null. */
    public Session of(UUID player) {
        return players.isEmpty() ? null : players.get(player);
    }

    /** Yetkilinin yaptigi kontrol; yoksa null. */
    public Session by(Player p) {
        return staff.get(p.getUniqueId());
    }

    /** Bu addaki oyuncunun suren kontrolu; yoksa null. */
    public Session find(String name) {
        for (Session s : players.values()) {
            if (s.name.equalsIgnoreCase(name)) {
                return s;
            }
        }
        return null;
    }

    boolean allows(Session s, Location to) {
        return s.area.player.near(to, rules().radius);
    }

    // ------------------------------------------------------------------ baslama

    /** Oyuncuyu bos bir kontrol alanina ceker; olmazsa nedenini isteyene yazar. */
    public void pull(Caller by, String wanted) {
        Player seen = Bukkit.getPlayerExact(wanted);
        if (seen == null) {
            pull(by, wanted, new Log.Past());
        } else {
            // Onceki kontrolleri hem yetkiliye soylenir hem itirafin cezasini belirler
            plugin.log().past(seen.getUniqueId().toString(), past -> pull(by, wanted, past));
        }
    }

    private void pull(Caller by, String wanted, Log.Past past) {
        game(() -> {
            Player p = Bukkit.getPlayerExact(wanted), me = by.player();
            Session s = find(wanted), mine = me == null ? null : staff.get(me.getUniqueId());
            if (me == null && by.discord == null) {
                // Bu arada cikmis
                return;
            }
            if (s != null) {
                takeOver(by, me, s);
            } else if (p == null) {
                by.say(plugin, "komut.oyuncu-yok", "oyuncu", wanted);
            } else if (p.equals(me)) {
                by.say(plugin, "komut.kendin");
            } else if (mine != null) {
                say(by, "zaten-yapiyorsun", "oyuncu", mine.name);
            } else if (p.hasPermission("roseac.kontrol")) {
                say(by, "yetkili-cekilemez", "oyuncu", p.getName());
            } else if (p.isDead()) {
                say(by, "olu", "oyuncu", p.getName());
            } else if (!areas.ready()) {
                say(by, "alan-yok");
            } else {
                List<String> busy = new ArrayList<>();
                players.values().forEach(x -> busy.add(x.area.name));
                Areas.Area a = areas.free(busy);
                if (a == null) {
                    say(by, "alan-dolu");
                } else {
                    start(by, me, p, a, past);
                }
            }
        });
    }

    private void start(Caller by, Player me, Player p, Areas.Area a, Log.Past past) {
        Rules r = rules();
        Session s = new Session(p.getUniqueId(), p.getName(), me == null ? null : me.getUniqueId(), me == null ? by.discord : null, by.name, a,
                Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID), r.call, past.confessions > 0 ? r.confessedAgain : r.confessed);
        if (past.controls > 0) {
            s.past = past.controls + " kez, son: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(past.time)) + ", " + past.result;
        }
        players.put(s.player, s);
        // Savasi kontrol bitirir: alandan cikinca oldurulmesin
        plugin.fights().stop(s.player);
        if (me != null) {
            staff.put(s.staff, s);
        }
        listen(true);
        inside.add(s.player);
        storeInside();
        s.line("Kontrol başladı. Yetkili: " + s.staffName + (me == null ? " (Discord)" : "") + ", oyuncu: " + s.name);
        Sched.player(plugin, p, () -> enter(s, p, true));
        say(p, "oyuncuya", "yetkili", s.staffName, "cagri", Session.clock(r.call), "sure", Session.clock(r.code),
                "itiraf", Punishments.format(s.confession.time), "kacma", Session.clock(r.escapeWait));
        attach(by, me, s);
        plugin.alerts().staff(text("basladi", "yetkili", s.staffName, "oyuncu", s.name));
        plugin.discord().control(s, true);
        show(s);
    }

    /** Kontrolu yapan (yeni baslayan ya da devralan) yerine gider ve bilgilendirilir. */
    private void attach(Caller by, Player me, Session s) {
        by.reply(plugin, me == null ? "kontrol.discorddan-basladi-uzak" : "kontrol.discorddan-basladi", "oyuncu", s.name);
        if (me == null) {
            return;
        }
        Sched.player(plugin, me, () -> arrive(s, me, true));
        say(me, "yetkiliye", "oyuncu", s.name, "isaret", rules().publicMark);
        if (!s.past.isEmpty()) {
            say(me, "onceki-kontroller", "oyuncu", s.name, "gecmis", s.past);
        }
    }

    /** Yetkilisi cikmis ya da Discord'dan yurutulen kontrolu baskasi surdurur. */
    private void takeOver(Caller by, Player me, Session s) {
        if (me != null ? me.getUniqueId().equals(s.staff) : by.discord.equals(s.remote)) {
            say(by, "zaten-yapiyorsun", "oyuncu", s.name);
        } else if (officer(s) != null) {
            say(by, "baskasinda", "oyuncu", s.name, "yetkili", s.staffName);
        } else if (me != null && staff.containsKey(me.getUniqueId())) {
            say(by, "zaten-yapiyorsun", "oyuncu", staff.get(me.getUniqueId()).name);
        } else {
            if (s.staff != null) {
                staff.remove(s.staff, s);
            }
            s.staff = me == null ? null : me.getUniqueId();
            s.remote = me == null ? by.discord : null;
            s.staffName = by.name;
            s.staffAway = 0;
            s.touched = System.currentTimeMillis();
            if (me != null) {
                staff.put(s.staff, s);
            }
            attach(by, me, s);
            say(Bukkit.getPlayer(s.player), "yetkili-dondu", "yetkili", s.staffName);
            s.line("Kontrolü " + s.staffName + " devraldı");
            changed(s);
        }
    }

    /** Oyuncunun is parcaciginda: alana alir ve sinirlar. */
    private void enter(Session s, Player p, boolean first) {
        if (!live(s) || !p.isOnline()) {
            return;
        }
        if (first) {
            s.from = Point.of(p.getLocation());
            s.flew = p.getAllowFlight();
        }
        p.closeInventory();
        p.leaveVehicle();
        // Sirtinda yolcu (evcil hayvan, oyuncu) olan isinlanamaz
        p.eject();
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) {
            s.mode = p.getGameMode();
            p.setGameMode(GameMode.ADVENTURE);
        }
        p.setAllowFlight(false);
        p.setFallDistance(0);
        PlayerData d = plugin.data(p);
        if (d != null) {
            d.frozen = false;
            // Kontrol sirasinda kendiliginden ceza kesilmesin
            d.controlled = true;
        }
        Location to = s.area.player.location();
        if (to != null) {
            Compat.teleport(p, to);
        }
        s.bar.addPlayer(p);
        Compat.sound(p, "block.note_block.pling", 1f, 0.7f);
    }

    /** Yetkilinin is parcaciginda. */
    private void arrive(Session s, Player p, boolean first) {
        if (!live(s) || !p.isOnline()) {
            return;
        }
        if (first) {
            // Izleyici modundaysa once eski yerine ve moduna doner
            plugin.watch().stop(p);
            s.staffFrom = Point.of(p.getLocation());
        }
        Location to = s.area.staffPlace().location();
        if (to != null) {
            Compat.teleport(p, to);
        }
        s.bar.addPlayer(p);
    }

    // ------------------------------------------------------------------ oyuncunun yapabildikleri

    /** /kontrol: gelecegini soyler, kod suresi baslar. Kodu komutla da yazabilir. */
    void answer(Player p, String rest) {
        Session s = of(p.getUniqueId());
        if (s == null) {
            return;
        }
        if (!rest.isEmpty()) {
            fromPlayer(s, p, rest);
            return;
        }
        game(() -> {
            if (!live(s)) {
                return;
            }
            if (s.stage == Stage.CAGRI) {
                s.line(s.name + " /kontrol yazdı");
                askCode(s, p);
                notify(s, "kabul-etti", "oyuncu", s.name);
            } else {
                say(p, s.stage == Stage.KOD ? "kod-yaz" : "kod-alindi", "sure", Session.clock(s.left));
            }
        });
    }

    private void askCode(Session s, Player p) {
        s.code = null;
        s.stage(Stage.KOD, rules().code);
        say(p, "kod-yaz", "sure", Session.clock(s.left));
        p.sendTitle(text("kod-baslik"), text("kod-alt", "sure", Session.clock(s.left)), 5, 80, 10);
        changed(s);
    }

    /** /itiraf: yanlislikla yazilmasin diye ikinci kez istenir. */
    void confess(Player p) {
        Session s = of(p.getUniqueId());
        if (s == null) {
            return;
        }
        game(() -> {
            if (!live(s)) {
                return;
            }
            Rules r = rules();
            long now = System.currentTimeMillis();
            if (now - s.confessedAt > 20_000L) {
                s.confessedAt = now;
                say(p, r.confessAuto ? "itiraf-onay" : "itiraf-onay-yetkili", "sure", Punishments.format(s.confession.time));
                return;
            }
            s.line(s.name + " itiraf etti");
            if (r.confessAuto) {
                finish(s, End.ITIRAF, s.staffName, s.confession.time, s.confession.reason);
                return;
            }
            s.stage(Stage.INCELEME, 0);
            say(p, "itiraf-alindi");
            notify(s, "itiraf-etti", "oyuncu", s.name);
            changed(s);
        });
    }

    // ------------------------------------------------------------------ sohbet

    /** Kontrol edilenin yazdigi: yalniz yetkilisiyle kendisi gorur. Her is parcacigindan cagrilabilir. */
    void fromPlayer(Session s, Player p, String message) {
        relay(s, "sohbet-oyuncu", s.name, message);
        if (s.remote != null) {
            plugin.discord().controlChat(s, Code.mask(message));
        }
        String code = Code.find(message);
        if (code != null) {
            if (!code.equals(s.code)) {
                game(() -> received(s, p, code));
            }
        } else if (s.waiting()) {
            int n = Code.digits(message);
            if (n > 0) {
                say(p, n == 9 || n == 10 ? "kod-gecersiz" : "kod-hane", "adet", n);
            }
        }
    }

    void fromStaff(Session s, String message) {
        relay(s, "sohbet-yetkili", s.staffName, message);
    }

    /** Discord'dan oyuncuya yazi. */
    public void message(Caller by, String name, String message) {
        ours(by, name, s -> {
            String t = message.replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
            if (t.isEmpty()) {
                by.say(plugin, "komut.gecersiz", "deger", "mesaj");
            } else if (Bukkit.getPlayer(s.player) == null) {
                by.say(plugin, "komut.oyuncu-yok", "oyuncu", s.name);
            } else {
                relay(s, "sohbet-yetkili", by.name, t);
                say(by, "mesaj-gitti", "oyuncu", s.name, "mesaj", t);
            }
        });
    }

    /** Kod yalnizca kontrolu yapana soylenir. @param result kod ya da neden soylenmedigi */
    public void code(Caller by, String name, Consumer<String> result) {
        ours(by, name, s -> {
            Player me = by.player();
            if (!(by.discord != null && by.discord.equals(s.remote) || me != null && me.getUniqueId().equals(s.staff))) {
                say(by, "kod-gizli", "yetkili", s.staffName);
            } else if (s.code == null) {
                say(by, "kod-yok", "oyuncu", s.name);
            } else {
                result.accept(s.code);
            }
        });
    }

    private void relay(Session s, String key, String name, String message) {
        String shown = text(key, "oyuncu", name, "mesaj", message);
        s.line(name + ": " + message);
        for (Player x : new Player[]{Bukkit.getPlayer(s.player), officer(s)}) {
            if (x != null) {
                x.sendMessage(shown);
            }
        }
    }

    private void received(Session s, Player p, String code) {
        if (!live(s)) {
            return;
        }
        boolean first = s.waiting();
        s.code = code;
        s.stage(Stage.INCELEME, 0);
        s.touched = System.currentTimeMillis();
        p.resetTitle();
        say(p, "kod-alindi");
        Sched.player(plugin, p, () -> Compat.sound(p, "entity.player.levelup", 0.7f, 1.4f));
        Player by = officer(s);
        if (s.remote != null) {
            plugin.discord().controlPing(s, s.name + (first ? " AnyDesk kodunu gönderdi, süre durdu." : " yeni bir AnyDesk kodu gönderdi."), true);
        }
        if (by != null) {
            TextComponent c = new TextComponent(TextComponent.fromLegacyText(text(first ? "kod-geldi" : "kod-degisti", "oyuncu", s.name, "kod", code)));
            c.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, code.replace(" ", "")));
            c.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(text("kopyala")))));
            by.spigot().sendMessage(c);
            buttons(by, s);
            Sched.player(plugin, by, () -> Compat.sound(by, "entity.player.levelup", 0.7f, 1.4f));
        }
        s.line("AnyDesk kodu geldi, süre durdu");
        changed(s);
    }

    /** Tiklanabilir kisayollar. */
    private void buttons(Player by, Session s) {
        String[][] all = {{"dugme-menu", "/kontrol"}, {"dugme-temiz", "/temiz " + s.name}, {"dugme-ban", "/kontrol ban"}};
        TextComponent[] line = new TextComponent[all.length];
        for (int i = 0; i < all.length; i++) {
            TextComponent c = new TextComponent(TextComponent.fromLegacyText(text(all[i][0]) + " "));
            // Yasak ve temiz bir tikla gitmesin: sohbete yazilir, Enter'i yetkili basar
            c.setClickEvent(new ClickEvent(i == 0 ? ClickEvent.Action.RUN_COMMAND : ClickEvent.Action.SUGGEST_COMMAND, all[i][1]));
            line[i] = c;
        }
        by.spigot().sendMessage(line);
    }

    // ------------------------------------------------------------------ yetkilinin yapabildikleri

    /** @param note sicile eklenecek not; bos olabilir */
    public void clean(Caller by, String name, String note) {
        end(by, name, End.TEMIZ, 0, note.trim());
    }

    public void cancel(Caller by, String name) {
        end(by, name, End.IPTAL, 0, "");
    }

    /** @param ms negatifse kontrol.yml'deki ilk secenek; @param why bossa varsayilan sebep */
    public void ban(Caller by, String name, long ms, String why) {
        end(by, name, End.HILE, ms < 0 ? rules().bans.get(0) : ms, why.trim().isEmpty() ? rules().cheat : why.trim());
    }

    private void end(Caller by, String name, End how, long ms, String why) {
        ours(by, name, s -> {
            Staff.Result cap = how == End.HILE ? plugin.staff().control(by.actor, s.name, ms) : null;
            if (cap != null) {
                by.refuse(cap.text);
                return;
            }
            Player me = officer(s), asker = by.player();
            finish(s, how, by.name, ms, why);
            by.reply(plugin, "kontrol.bitti", "yetkili", by.name, "oyuncu", s.name, "sonuc", s.result);
            // Kontrolu yapana finish soyler, bildirimleri acik olana duyuru gider
            if (asker == null || !asker.equals(me) && !plugin.alerts().enabled(asker)) {
                by.tell(plugin, "kontrol.bitti", "yetkili", by.name, "oyuncu", s.name, "sonuc", s.result);
            }
        });
    }

    /** Sureye bir dakika ekler. */
    public void extend(Caller by, String name) {
        ours(by, name, s -> {
            if (!s.waiting()) {
                say(by, "sure-yok");
                return;
            }
            s.left = Math.min(3600, s.left + 60);
            s.total = Math.max(s.total, s.left);
            s.line(by.name + " süreyi 1 dakika uzattı");
            say(by, "sure-uzadi", "sure", Session.clock(s.left));
            say(Bukkit.getPlayer(s.player), "sure-uzadi", "sure", Session.clock(s.left));
            changed(s);
        });
    }

    /** Kod beklenirken: kodu baska yoldan aldi, sure durur. Kod geldiyse: yeniden istenir. */
    public void toggleCode(Caller by, String name) {
        ours(by, name, s -> {
            Player p = Bukkit.getPlayer(s.player);
            if (!s.waiting()) {
                s.line(by.name + " kodu yeniden istedi");
                say(by, "kod-istendi", "oyuncu", s.name);
                if (p != null) {
                    askCode(s, p);
                } else {
                    s.code = null;
                    s.stage(Stage.KOD, rules().code);
                    changed(s);
                }
                return;
            }
            s.stage(Stage.INCELEME, 0);
            s.line(by.name + " süreyi durdurdu");
            say(by, "sure-durdu", "oyuncu", s.name);
            if (p != null) {
                p.resetTitle();
                say(p, "kod-alindi");
            }
            changed(s);
        });
    }

    /** Oyuncu yetkilinin istegiyle oyundan cikabilsin. */
    public void toggleLeave(Caller by, String name) {
        ours(by, name, s -> {
            s.mayLeave = !s.mayLeave;
            s.line(by.name + (s.mayLeave ? " çıkış izni verdi" : " çıkış iznini kaldırdı"));
            say(by, s.mayLeave ? "cikis-izni" : "cikis-izni-yok", "oyuncu", s.name);
            say(Bukkit.getPlayer(s.player), s.mayLeave ? "cikabilirsin" : "cikamazsin", "sure", Session.clock(rules().escapeWait));
            changed(s);
        });
    }

    /** Suren kontrolde bir is; kontrol yoksa isteyene soylenir. */
    private void ours(Caller by, String name, Consumer<Session> what) {
        game(() -> {
            Session s = find(name);
            if (s == null) {
                say(by, "degil", "oyuncu", name);
                return;
            }
            if (by.discord != null) {
                s.touched = System.currentTimeMillis();
            }
            what.accept(s);
        });
    }

    // ------------------------------------------------------------------ saniyede bir

    private void tick() {
        if (players.isEmpty()) {
            return;
        }
        for (Session s : active()) {
            try {
                tick(s);
            } catch (RuntimeException e) {
                plugin.error(e);
            }
        }
    }

    private void tick(Session s) {
        Rules r = rules();
        Player p = Bukkit.getPlayer(s.player);
        if (p == null && banned(s)) {
            finish(s, End.BASKA, s.bannedBy.isEmpty() ? s.staffName : s.bannedBy, 0, "");
            return;
        }
        if (s.remote != null && System.currentTimeMillis() - s.touched > r.remoteWait * 1000L) {
            s.line("Discord'daki yetkili uzun süre bir şey yapmadı");
            finish(s, End.IPTAL, s.staffName, 0, "");
            return;
        }
        if (!s.attended()) {
            // Yetkili yokken oyuncunun suresi islemez
            if (++s.staffAway >= r.staffWait) {
                finish(s, End.IPTAL, s.staffName, 0, "");
            } else {
                show(s);
            }
            return;
        }
        if (p == null) {
            if (!s.mayLeave && !s.kicked && ++s.away >= r.escapeWait) {
                finish(s, End.KACMA, s.staffName, r.escaped.time, r.escaped.reason);
            } else {
                show(s);
            }
            return;
        }
        Sched.player(plugin, p, () -> {
            Location to = live(s) && !allows(s, p.getLocation()) ? s.area.player.location() : null;
            if (to != null) {
                p.setFallDistance(0);
                Compat.teleport(p, to);
            }
        });
        if (s.waiting() && --s.left <= 0) {
            if (s.stage == Stage.CAGRI) {
                s.line("Çağrı süresi doldu, kod süresi başladı");
                askCode(s, p);
            } else {
                finish(s, End.GELMEME, s.staffName, r.absent.time, r.absent.reason);
            }
            return;
        }
        if (s.stage == Stage.CAGRI) {
            p.sendTitle(text("cagri-baslik"), text("cagri-alt", "sure", Session.clock(s.left)), 0, 40, 5);
        } else if (s.stage == Stage.KOD && (s.left == 60 || s.left == 30 || s.left == 10)) {
            p.sendTitle(text("kod-baslik"), text("kod-alt", "sure", Session.clock(s.left)), 5, 60, 10);
            say(p, "kod-yaz", "sure", Session.clock(s.left));
            Sched.player(plugin, p, () -> Compat.sound(p, "block.note_block.pling", 1f, 0.6f));
        }
        show(s);
    }

    /** Ustteki sure cubugu; ikisi de gorur. */
    private void show(Session s) {
        String key;
        int left = s.left, total = s.total;
        if (!s.attended()) {
            key = "cubuk-yetkili-yok";
            total = rules().staffWait;
            left = total - s.staffAway;
        } else if (Bukkit.getPlayer(s.player) == null) {
            key = s.mayLeave || s.kicked ? "cubuk-disarida" : "cubuk-cikti";
            total = rules().escapeWait;
            left = total - s.away;
        } else {
            key = s.stage == Stage.CAGRI ? "cubuk-cagri" : s.stage == Stage.KOD ? "cubuk-kod" : "cubuk-inceleme";
        }
        s.bar.setTitle(text(key, "oyuncu", s.name, "yetkili", s.staffName, "sure", Session.clock(Math.max(0, left))));
        s.bar.setColor(s.stage == Stage.INCELEME ? BarColor.GREEN : s.stage == Stage.KOD ? BarColor.RED : BarColor.YELLOW);
        s.bar.setProgress(key.equals("cubuk-inceleme") || key.equals("cubuk-disarida") ? 1 : Math.max(0, Math.min(1, left / (double) Math.max(1, total))));
    }

    // ------------------------------------------------------------------ giris, cikis, baska yoldan yasak

    /** Bir yetkili ya da konsol oyuncuyu yasaklayan bir komut yazdi mi; ban eklentileri boyle anlasilir. */
    public void command(CommandSender sender, String by, String line) {
        if (players.isEmpty()) {
            return;
        }
        String[] w = line.trim().split("\\s+");
        String c = w[0].replaceFirst("^/", "").toLowerCase(Locale.ROOT);
        c = c.substring(c.indexOf(':') + 1);
        Command known = plugin.commands().find(c);
        if (known != null && !known.testPermissionSilent(sender)) {
            // Izni yok, komut calismayacak
            return;
        }
        if (c.contains("ban") && !c.matches(".*(unban|banl|bansorgu|baninfo|checkban|banhistory).*")) {
            for (int i = 1; i < w.length; i++) {
                banned(w[i], by);
            }
        }
    }

    /** Oyuncu kontrol disindan yasaklaniyor: cikinca kacti sayilmaz. */
    public void banned(String name, String by) {
        Session s = players.isEmpty() ? null : find(name);
        if (s != null) {
            s.bannedBy = by;
            s.bannedAt = System.currentTimeMillis();
        }
    }

    @SuppressWarnings("deprecation")
    private boolean banned(Session s) {
        return System.currentTimeMillis() - s.bannedAt < 15_000L || plugin.bans().of(s.name) != null || Bukkit.getBanList(BanList.Type.NAME).isBanned(s.name);
    }

    void kicked(Player p) {
        Session s = of(p.getUniqueId());
        if (s != null) {
            s.kicked = true;
        }
    }

    void quit(Player p) {
        Session s = of(p.getUniqueId());
        if (s != null) {
            s.bar.removePlayer(p);
            restore(s, p);
            s.line(s.name + (s.kicked ? " atıldı" : " çıktı"));
            if (!banned(s)) {
                notify(s, s.mayLeave || s.kicked ? "disarida" : "cikti", "oyuncu", s.name, "sure", Session.clock(Math.max(0, rules().escapeWait - s.away)));
            }
            plugin.discord().control(s, false);
        }
        s = by(p);
        if (s != null) {
            s.bar.removePlayer(p);
            s.staffAway = 0;
            s.line(s.staffName + " çıktı");
            say(Bukkit.getPlayer(s.player), "yetkili-cikti", "yetkili", s.staffName);
            plugin.discord().control(s, false);
        }
    }

    public void join(Player p) {
        UUID id = p.getUniqueId();
        Session s = of(id);
        if (s != null) {
            s.kicked = false;
            s.line(s.name + " geri geldi");
            // Giriste baska yere isinlayan eklentilerden sonra
            Sched.later(plugin, () -> Sched.player(plugin, p, () -> {
                enter(s, p, false);
                say(p, s.stage == Stage.INCELEME ? "kod-alindi" : s.stage == Stage.KOD ? "kod-yaz" : "geri-geldin", "sure", Session.clock(s.left));
            }), 3);
            notify(s, "dondu", "oyuncu", s.name);
            Sched.later(plugin, () -> plugin.discord().control(s, false), 5);
            return;
        }
        Session mine = by(p);
        if (mine != null) {
            mine.staffAway = 0;
            Sched.later(plugin, () -> Sched.player(plugin, p, () -> arrive(mine, p, false)), 20);
            say(p, "geri-dondun", "oyuncu", mine.name);
            say(Bukkit.getPlayer(mine.player), "yetkili-dondu", "yetkili", mine.staffName);
            Sched.later(plugin, () -> plugin.discord().control(mine, false), 5);
        } else if (inside.contains(id)) {
            // Kontrol o yokken bitti ya da sunucu yarida kapandi: alanda kalmasin
            Sched.later(plugin, () -> Sched.player(plugin, p, () -> {
                if (p.isOnline() && of(id) == null) {
                    leave(p, exit(p.getWorld().getName()));
                }
            }), 20);
        }
    }

    // ------------------------------------------------------------------ bitis

    private void finish(Session s, End how, String by, long ms, String why) {
        if (!players.remove(s.player, s)) {
            return;
        }
        if (s.staff != null) {
            staff.remove(s.staff, s);
        }
        listen(!players.isEmpty());
        s.bar.removeAll();
        Player p = Bukkit.getPlayer(s.player), me = officer(s);
        boolean ban = how != End.TEMIZ && how != End.IPTAL && how != End.BASKA;
        String result = plugin.messages().plain("kontrol.sonuc-" + how.key, "sure", Punishments.format(ms), "sebep", why);
        if (how == End.TEMIZ && !why.isEmpty()) {
            result += " (" + why + ")";
        }
        s.cleared = how == End.TEMIZ;
        s.cancelled = how == End.IPTAL;
        // En son: Discord karti baska is parcaciginda buna bakar
        s.result = result;
        if (p != null) {
            p.resetTitle();
        }
        if (ban) {
            Staff.Result out = plugin.staff().ban(Staff.Actor.control(by), s.name, ms, why);
            if (!out.ok && me != null) {
                me.sendMessage(out.text);
            }
            if (p != null) {
                // Ban eklentisi atmazsa alanda kilitli kalmasin
                Sched.later(plugin, () -> {
                    if (p.isOnline() && of(s.player) == null) {
                        say(me, "atilmadi", "oyuncu", s.name);
                        Sched.player(plugin, p, () -> release(s, p, false));
                    }
                }, 80);
            }
        } else if (p != null) {
            say(p, how == End.TEMIZ ? "temizsin" : "iptal-oyuncu");
            if (how == End.TEMIZ) {
                p.sendTitle(text("temiz-baslik"), text("temiz-alt"), 5, 60, 15);
            }
            Sched.player(plugin, p, () -> {
                release(s, p, how == End.IPTAL);
                PlayerData d = plugin.data(p);
                if (d != null && how == End.TEMIZ) {
                    Arrays.fill(d.vl, 0);
                }
            });
        }
        if (me != null) {
            Sched.player(plugin, me, () -> back(me, s.staffFrom, how == End.IPTAL));
        }
        if (how != End.IPTAL) {
            // Raporlar kontrolle sonuclandi; yarida kalan kontrol onlari silmez
            plugin.reports().close(s.player.toString(), how == End.TEMIZ ? Reports.End.TEMIZ : Reports.End.YASAK, by, x -> {
                if (x != null) {
                    say(me, "raporlar-silindi", "adet", x.count, "oyuncu", s.name);
                }
            });
        }
        if (how != End.IPTAL) {
            plugin.log().control(s.name, s.player.toString(), by, how.key, result);
        }
        if (ban && rules().announce) {
            Compat.broadcast(text("duyuru", "oyuncu", s.name, "sebep", why, "sure", Punishments.format(ms)));
        }
        plugin.alerts().staff(text("bitti", "yetkili", by, "oyuncu", s.name, "sonuc", result));
        if (me != null && !plugin.alerts().enabled(me)) {
            say(me, "bitti", "yetkili", by, "oyuncu", s.name, "sonuc", result);
        }
        plugin.discord().control(s, true);
        s.line("Kontrol bitti: " + result + " (" + by + ")");
        long keep = rules().keep;
        if (keep > 0) {
            plugin.log().background(() -> write(s));
        }
    }

    private void restore(Session s, Player p) {
        if (s.mode != null) {
            p.setGameMode(s.mode);
        }
        if (s.flew) {
            p.setAllowFlight(true);
        }
    }

    private void release(Session s, Player p, boolean old) {
        restore(s, p);
        Location to = old && s.from != null ? s.from.location() : null;
        leave(p, to == null ? exit(s.from == null ? "" : s.from.world) : to);
    }

    private void leave(Player p, Location to) {
        PlayerData d = plugin.data(p);
        if (d != null) {
            d.controlled = false;
        }
        p.setFallDistance(0);
        Compat.teleport(p, to);
        inside.remove(p.getUniqueId());
        storeInside();
    }

    private void back(Player p, Point from, boolean old) {
        Location to = old && from != null ? from.location() : null;
        Compat.teleport(p, to == null ? exit(from == null ? "" : from.world) : to);
    }

    /** Belirlenen cikis, yoksa HubThat'in spawn'i, o da yoksa ana dunyanin dogma noktasi. */
    private Location exit(String world) {
        Point own = areas.exit();
        Location l = own == null ? null : own.location();
        Plugin hub = l != null ? null : Bukkit.getPluginManager().getPlugin("HubThat");
        if (hub != null) {
            for (Point p : Areas.hubThat(hub.getDataFolder(), world, rules().hubFirst)) {
                l = p.location();
                if (l != null) {
                    break;
                }
            }
        }
        if (l != null) {
            return l;
        }
        World w = Bukkit.getWorlds().get(0);
        return w.getSpawnLocation().add(0.5, 0, 0.5);
    }

    private void storeInside() {
        List<String> out = new ArrayList<>();
        inside.forEach(id -> out.add(id.toString()));
        plugin.state().set("kontrol-icerde", out.isEmpty() ? null : out);
    }

    /** Eklenti kapaniyor: kimse ceza almaz, alandakiler cikarilir. Folia'da kapanirken isinlanilamaz, girince cikarilirlar. */
    public void close() {
        for (Session s : active()) {
            players.remove(s.player, s);
            s.cancelled = true;
            s.result = "Sunucu kapandı, kontrol yarıda kaldı";
            plugin.discord().control(s, true);
            s.line("Sunucu kapandı, kontrol yarıda kaldı");
            try {
                s.bar.removeAll();
                Player p = Bukkit.getPlayer(s.player), me = officer(s);
                if (!Sched.FOLIA && p != null) {
                    say(p, "iptal-oyuncu");
                    release(s, p, false);
                }
                if (!Sched.FOLIA && me != null) {
                    back(me, s.staffFrom, false);
                }
            } catch (RuntimeException e) {
                plugin.error(e);
            }
            if (rules().keep > 0) {
                write(s);
            }
        }
    }

    // ------------------------------------------------------------------ konusma kaydi

    private Path folder() {
        return new File(plugin.getDataFolder(), "kontrol-kayitlari").toPath();
    }

    private void write(Session s) {
        try {
            Files.createDirectories(folder());
            String name = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date(s.started)) + "_" + s.name.replaceAll("[^A-Za-z0-9_.-]", "_") + ".txt";
            Files.write(folder().resolve(name), s.lines(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().warning("Kontrol kaydı yazılamadı: " + e.getMessage());
        }
        prune();
    }

    private void prune() {
        File[] all = folder().toFile().listFiles((d, n) -> n.endsWith(".txt"));
        long keep = rules().keep;
        if (all == null || keep <= 0) {
            return;
        }
        for (File f : all) {
            if (System.currentTimeMillis() - f.lastModified() > keep && !f.delete()) {
                plugin.getLogger().warning("Eski kontrol kaydı silinemedi: " + f.getName());
            }
        }
    }
}
