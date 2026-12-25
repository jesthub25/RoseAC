package org.jestron.roseac.violation;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.BanRules;
import org.jestron.roseac.config.LimitRules.Kind;
import org.jestron.roseac.config.Messages;
import org.jestron.roseac.config.Penalties;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.VpnRules;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.server.Countdown;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Yetkili islemleri tek yerden: oyun ici komut, menu ve Discord ayni yolu kullanir. Ana (Folia'da genel) is parcaciginda cagrilir. */
public final class Staff {

    /** Islemin sonucu. */
    public static final class Result {
        public final boolean ok;
        /** Renkli, onekli ileti. */
        public final String text;

        Result(boolean ok, String text) {
            this.ok = ok;
            this.text = text;
        }

        /** Discord icin: renksiz. */
        public String plain() {
            return ChatColor.stripColor(text);
        }
    }

    /** Islemi yapan. */
    public static final class Actor {
        final String name;
        /** Oyun icinden ya da konsoldansa; Discord'dansa null. */
        final CommandSender sender;
        /** Sunucu yetkililerine de islem yapabilir. */
        final boolean top;
        /** Eklentinin kendi islemi: duyurusunu kendisi yapar. */
        private boolean quiet;
        /** Yetki sinirinda sayilan kimlik: oyuncu UUID'si ya da "d" + Discord numarasi. Bossa sayilmaz (konsol, eklentinin kendisi). */
        final String id;
        /** Discord yoneticisi. */
        boolean master;
        final Set<String> roles = new HashSet<>();

        public Actor(CommandSender sender) {
            this.name = sender.getName();
            this.id = sender instanceof Player ? ((Player) sender).getUniqueId().toString() : "";
            this.sender = sender;
            this.top = !(sender instanceof Player) || sender.hasPermission("roseac.admin");
        }

        /** Hile kontrolunun sonucu: yetkilinin adiyla, ama Discord'dan gelmis gibi duyurulmadan. */
        public static Actor control(String name) {
            Actor a = new Actor(name, true);
            a.quiet = true;
            return a;
        }

        public String name() {
            return name;
        }

        /**
         * Discord'dan yapan; yetki sinirina girer.
         *
         * @param player eslenmis hesabi; yoksa null
         * @param master Discord yoneticisi: sinira takilmaz
         */
        public static Actor discord(String name, String user, UUID player, boolean top, boolean master, Collection<String> roles) {
            Actor a = new Actor(name, top, player == null ? "d" + user : player.toString());
            a.master = master;
            a.roles.addAll(roles);
            return a;
        }

        public Actor(String discordName, boolean top) {
            this(discordName, top, "");
        }

        private Actor(String discordName, boolean top, String id) {
            this.id = id;
            String n = discordName.replaceAll("[\\p{Cntrl}\u00a7]+", "").trim();
            this.name = n.isEmpty() ? "?" : n.length() > 32 ? n.substring(0, 32) : n;
            this.sender = null;
            this.top = top;
        }
    }

    private final RoseAC plugin;

    public Staff(RoseAC plugin) {
        this.plugin = plugin;
    }

    /** Konsol komutuna girecek ad: Java adlari ve Bedrock on ekleri (. * + -). */
    public static boolean valid(String name) {
        return name.matches("[A-Za-z0-9_.*+-]{1,32}");
    }

    /** Sebep tek satir, renksiz ve makul uzunlukta olur. */
    private String reason(String s) {
        String t = s == null ? "" : ChatColor.stripColor(s).replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
        return t.isEmpty() ? plugin.messages().plain("komut.varsayilan-sebep") : t.length() > 200 ? t.substring(0, 200) : t;
    }

    private Result done(Actor by, String key, Object... args) {
        String text = plugin.messages().text(key, args);
        if (by.quiet) {
            plugin.getLogger().info(by.name + ": " + plugin.messages().plain(key, args));
        } else if (by.sender == null) {
            // Discord'dan yapilan her islem oyundaki yetkililere ve konsola duyurulur
            plugin.alerts().staff(plugin.messages().text("discord.islem", "yetkili", by.name, "islem", plugin.messages().bare(key, args)));
        } else if (by.sender instanceof Player) {
            plugin.getLogger().info(by.name + ": " + plugin.messages().plain(key, args));
        }
        return new Result(true, text);
    }

    private Result fail(String key, Object... args) {
        return new Result(false, plugin.messages().text(key, args));
    }

    private static Player find(String name) {
        return Bukkit.getPlayerExact(name);
    }

    private Result blocked(Actor by, String name, Player online) {
        if (!valid(name)) {
            return fail("komut.gecersiz", "deger", name);
        }
        if (by.sender != null && by.sender.getName().equalsIgnoreCase(name)) {
            return fail("komut.kendin");
        }
        if (!by.top && (online != null && online.hasPermission("roseac.admin") || operator(name))) {
            return fail("komut.korumali", "oyuncu", name);
        }
        return null;
    }

    private static boolean operator(String name) {
        return Bukkit.getOperators().stream().anyMatch(o -> name.equalsIgnoreCase(o.getName()));
    }

    /** Yetki siniri. @return yapabilirse null */
    private Result over(Actor by, Kind k, long ms) {
        String no = plugin.limits().check(by, k, ms);
        return no == null ? null : new Result(false, no);
    }

    /** Hile kontrolunu yapanin ban karari; kendiliginden verilen banlar buraya gelmez. @return yapabilirse null */
    public Result control(Actor by, String name, long ms) {
        Result no = over(by, Kind.BAN, ms);
        if (no == null) {
            plugin.limits().note(by, Kind.BAN, name);
        }
        return no;
    }

    // ------------------------------------------------------------------ atma ve ban

    public Result kick(Actor by, String name, String why) {
        Player p = find(name);
        Result no = blocked(by, name, p);
        if (no != null) {
            return no;
        }
        if (p == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        Result cap = over(by, Kind.ATMA, -1);
        if (cap != null) {
            return cap;
        }
        plugin.limits().note(by, Kind.ATMA, p.getName());
        String reason = reason(why);
        List<String> commands = plugin.punishments().kickCommands;
        if (commands.isEmpty()) {
            String text = plugin.messages().text("kick.mesaj-yetkili", "sebep", reason, "oyuncu", p.getName(), "yetkili", by.name);
            Sched.player(plugin, p, () -> p.kickPlayer(text));
        } else {
            dispatch(commands, by, p.getName(), p.getUniqueId().toString(), reason, 0);
        }
        report(by, p.getName(), p.getUniqueId().toString(), "yetkili-kick", "sunucudan atıldı", reason, "", false);
        return done(by, "komut.atildi", "oyuncu", p.getName(), "sebep", reason);
    }

    /** Yasaklar baska bir eklentinin komutlariyla mi veriliyor (cezalar.yml > yetkili). */
    public boolean foreign() {
        return !plugin.punishments().banCommands.isEmpty();
    }

    /** @param ms 0 = suresiz */
    public Result ban(Actor by, String wanted, long ms, String why) {
        Player p = find(wanted);
        Result no = blocked(by, wanted, p);
        if (no != null) {
            return no;
        }
        String name = p == null ? wanted : p.getName(), reason = reason(why), duration = Punishments.format(ms);
        UUID id = p == null ? Compat.cachedId(wanted) : p.getUniqueId();
        Result cap = over(by, Kind.BAN, ms);
        if (cap != null) {
            return cap;
        }
        plugin.limits().note(by, Kind.BAN, name);
        plugin.controls().banned(name, by.name);
        Ban b = new Ban(id == null ? null : id.toString(), name, keepAddress(p), reason, by.name, source(by), System.currentTimeMillis(), ms);
        if (foreign()) {
            dispatch(plugin.punishments().banCommands, by, name, b.uuid, reason, ms);
        } else {
            plugin.bans().place(b, "");
        }
        plugin.punisher().forget(name);
        plugin.log().punishment(new Violations.Record(name, b.uuid, by.name, duration), "yetkili-ban", reason);
        plugin.discord().ban(b, null);
        if (plugin.banRules().announce && !by.quiet) {
            Compat.broadcast(plugin.messages().text("yasak.duyuru", "oyuncu", name, "sebep", reason, "sure", duration, "yetkili", by.name));
        }
        Result out = done(by, "komut.yasaklandi", "oyuncu", name, "sure", duration, "sebep", reason);
        // Yazim yanlisi olabilir: ad yine de yasaklidir
        return id == null && Compat.knowsPlayers() ? new Result(true, out.text + "\n" + plugin.messages().text("yasak.hic-girmemis", "oyuncu", name)) : out;
    }

    private String keepAddress(Player p) {
        String ip = p == null || plugin.banRules().neighbours == BanRules.Neighbours.KAPALI ? "" : Bans.address(p);
        return Bans.local(ip) ? "" : ip;
    }

    private static String source(Actor by) {
        return by.quiet ? "Hile kontrolü" : by.sender == null ? "Discord" : by.sender instanceof Player ? "Oyun" : "Konsol";
    }

    /** @param wanted cevrimici oyuncu ya da IP adresi */
    public Result banAddress(Actor by, String wanted, long ms, String why) {
        Player p = find(wanted);
        String ip = p == null ? wanted : Bans.address(p);
        if (p == null && !Bans.numeric(wanted)) {
            return fail("yasak.ip-kime", "deger", wanted);
        }
        if (p != null) {
            Result no = blocked(by, p.getName(), p);
            if (no != null) {
                return no;
            }
        }
        if (Bans.local(ip)) {
            return fail("yasak.ip-yerel");
        }
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (Bans.address(o).equals(ip) && (o.hasPermission("roseac.admin") || o.equals(by.sender))) {
                return fail("komut.korumali", "oyuncu", o.getName());
            }
        }
        Result cap = over(by, Kind.BAN, ms);
        if (cap != null) {
            return cap;
        }
        plugin.limits().note(by, Kind.BAN, p == null ? "IP" : p.getName());
        String reason = reason(why), duration = Punishments.format(ms);
        Ban b = new Ban(Ban.ADDRESS, p == null ? "" : p.getName(), ip, reason, by.name, source(by), System.currentTimeMillis(), ms);
        plugin.bans().place(b, "");
        if (p != null) {
            plugin.controls().banned(p.getName(), by.name);
            plugin.log().punishment(new Violations.Record(p.getName(), p.getUniqueId().toString(), by.name, duration), "ip-ban", reason);
        }
        plugin.discord().ban(b, null);
        return done(by, "yasak.ip-yasaklandi", "adres", b.shown(), "sure", duration, "sebep", reason);
    }

    public Result unban(Actor by, String name) {
        return unban(by, name, "");
    }

    /** @param what oyuncu adi, IP adresi ya da yasak numarasi (#12) */
    public Result unban(Actor by, String what, String why) {
        boolean ip = Bans.numeric(what) && !Bans.local(what), number = what.matches("#\\d{1,18}");
        if (!valid(what) && !ip && !number) {
            return fail("komut.gecersiz", "deger", what);
        }
        String reason = why == null || why.trim().isEmpty() ? "" : reason(why);
        Result cap = over(by, Kind.AF, -1);
        if (cap != null) {
            return cap;
        }
        boolean waiting = plugin.punisher().forget(what);
        List<Ban> ended = plugin.bans().remove(what, by.name, reason);
        boolean listed = !number && Bans.pardon(what, ip);
        for (Ban b : ended) {
            Bans.pardon(b.address() ? b.ip : b.name, b.address());
        }
        boolean commands = !ip && !number && !plugin.punishments().unbanCommands.isEmpty();
        if (commands) {
            dispatch(plugin.punishments().unbanCommands, by, what, ended.isEmpty() ? "-" : ended.get(0).uuid, reason, 0);
        } else if (ended.isEmpty() && !listed && !waiting) {
            return fail("komut.yasakli-degil", "oyuncu", what);
        }
        if (ended.isEmpty()) {
            Ban b = new Ban(ip ? Ban.ADDRESS : null, ip ? "" : what, ip ? what : "", "", "", source(by), System.currentTimeMillis(), 0);
            b.removedBy = by.name;
            b.removedAt = b.time;
            b.removedReason = reason;
            ended = Collections.singletonList(b);
        }
        plugin.limits().note(by, Kind.AF, what);
        for (Ban b : ended) {
            plugin.log().punishment(new Violations.Record(b.name.isEmpty() ? b.shown() : b.name, b.uuid, by.name, ""), "af", reason.isEmpty() ? "Yasağı kaldırıldı" : reason);
            plugin.discord().unban(b, false);
        }
        return done(by, "komut.affedildi", "oyuncu", number || ip ? ended.get(0).shown() : ended.get(0).name);
    }

    // ------------------------------------------------------------------ VPN

    /** VPN ile giris izni. */
    public Result vpn(Actor by, String name, boolean on) {
        if (!valid(name)) {
            return fail("komut.gecersiz", "deger", name);
        }
        return plugin.vpn().allow(name, on) ? done(by, on ? "vpn.izin-verildi" : "vpn.izin-kalkti", "oyuncu", name) : fail(on ? "vpn.zaten-izinli" : "vpn.izinli-degil", "oyuncu", name);
    }

    public Result vpnMode(Actor by, VpnRules.Mode mode) {
        String text = plugin.messages().text("vpn.modlar." + mode.name().toLowerCase(Locale.ENGLISH));
        return plugin.vpnMode(mode) ? done(by, "vpn.mod-degisti", "mod", text) : fail("vpn.yazilamadi");
    }

    // ------------------------------------------------------------------ susturma

    /** @param ms 0 = suresiz */
    public Result mute(Actor by, String wanted, long ms, String why) {
        Player p = find(wanted);
        Result no = blocked(by, wanted, p);
        if (no != null) {
            return no;
        }
        String name = p == null ? wanted : p.getName(), reason = reason(why), duration = Punishments.format(ms);
        UUID id = p == null ? Compat.cachedId(wanted) : p.getUniqueId();
        Result cap = over(by, Kind.MUTE, ms);
        if (cap != null) {
            return cap;
        }
        plugin.limits().note(by, Kind.MUTE, name);
        boolean again = plugin.mutes().of(name) != null;
        Ban b = new Ban(id == null ? null : id.toString(), name, "", reason, by.name, source(by), System.currentTimeMillis(), ms);
        plugin.mutes().place(b);
        plugin.log().punishment(new Violations.Record(name, b.uuid, by.name, duration), "mute", reason);
        plugin.discord().mute(b);
        if (plugin.chatRules().announce) {
            Compat.broadcast(plugin.messages().text("mute.duyuru", plugin.mutes().args(b)));
        } else {
            inform(by, "mute.haber", plugin.mutes().args(b));
        }
        Result out = done(by, again ? "mute.degisti" : "mute.susturuldu", plugin.mutes().args(b));
        return id == null && Compat.knowsPlayers() ? new Result(true, out.text + "\n" + plugin.messages().text("mute.hic-girmemis", "oyuncu", name)) : out;
    }

    /** Sohbet filtresinin karari. */
    public void autoMute(UUID id, String name, long ms, String reason, String message) {
        Ban b = new Ban(id.toString(), name, "", reason, Ban.SELF, Mutes.FILTER, System.currentTimeMillis(), ms);
        b.message = message;
        plugin.mutes().place(b);
        plugin.log().punishment(new Violations.Record(name, b.uuid, Ban.SELF, message), "oto-mute", reason);
        plugin.discord().mute(b);
        if (plugin.chatRules().autoAnnounce) {
            Compat.broadcast(plugin.messages().text("mute.oto-duyuru", plugin.mutes().args(b)));
        }
        List<Object> args = new ArrayList<>(Arrays.asList(plugin.mutes().args(b)));
        args.addAll(Arrays.asList("mesaj", message));
        news("mute.oto-haber", args.toArray());
    }

    /** @param what oyuncu adi ya da #numara */
    public Result unmute(Actor by, String what, String why) {
        if (!valid(what) && !what.matches("#\\d{1,18}")) {
            return fail("komut.gecersiz", "deger", what);
        }
        // Susturulan moderator kendi cezasini kaldiramaz
        Ban own = by.top || by.sender == null ? null : plugin.mutes().of(by.name);
        if (own != null && (own.name.equalsIgnoreCase(what) || what.equals("#" + own.id))) {
            return fail("komut.kendin");
        }
        String reason = why == null || why.trim().isEmpty() ? "" : reason(why);
        Result cap = over(by, Kind.AF, -1);
        if (cap != null) {
            return cap;
        }
        List<Ban> ended = plugin.mutes().remove(what, by.name, reason);
        if (ended.isEmpty()) {
            return fail("mute.susturulu-degil", "oyuncu", what);
        }
        plugin.limits().note(by, Kind.AF, ended.get(0).name);
        for (Ban b : ended) {
            plugin.log().punishment(new Violations.Record(b.name, b.uuid, by.name, ""), "unmute", reason.isEmpty() ? "Susturması kaldırıldı" : reason);
            plugin.discord().unmute(b, false);
            Player p = Mutes.online(b);
            if (p != null) {
                plugin.messages().send(p, "mute.bitti");
            }
        }
        inform(by, "mute.kaldirildi-haber", "oyuncu", ended.get(0).name, "yetkili", by.name);
        return done(by, "mute.kaldirildi", "oyuncu", ended.get(0).name);
    }

    /** Sohbet filtresinin haberleri: susturma izni olanlara ve konsola. */
    public void news(String key, Object... args) {
        inform(null, key, args);
        plugin.getLogger().info(plugin.messages().plain(key, args));
    }

    /** Susturma izni olan diger yetkililere. */
    private void inform(Actor by, String key, Object... args) {
        // Discord'dan yapilan is bildirimleri acik yetkililere zaten duyurulur
        boolean told = by != null && by.sender == null;
        String text = plugin.messages().text(key, args);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("roseac.mute") && (by == null || !p.equals(by.sender)) && !(told && plugin.alerts().enabled(p))) {
                p.sendMessage(text);
            }
        }
    }

    // ------------------------------------------------------------------ sohbet kontrolu

    public Result lockChat(Actor by, boolean on) {
        if (plugin.chatGuard().locked() == on) {
            return fail(on ? "sohbetkontrol.zaten-kilitli" : "sohbetkontrol.zaten-acik");
        }
        plugin.chatGuard().lock(on);
        Compat.broadcast(plugin.messages().text(on ? "sohbetkontrol.kilitlendi" : "sohbetkontrol.acildi", "yetkili", by.name));
        return done(by, on ? "sohbetkontrol.kilitledin" : "sohbetkontrol.actin");
    }

    /** @param seconds 0 = kapali */
    public Result slowChat(Actor by, int seconds) {
        plugin.chatGuard().slow(seconds);
        int now = plugin.chatGuard().slow();
        Compat.broadcast(plugin.messages().text(now > 0 ? "sohbetkontrol.yavaslatildi" : "sohbetkontrol.yavas-bitti", "yetkili", by.name, "sure", now));
        return done(by, now > 0 ? "sohbetkontrol.yavaslattin" : "sohbetkontrol.yavas-kapattin", "sure", now);
    }

    public Result clearChat(Actor by) {
        plugin.chatGuard().clear();
        Compat.broadcast(plugin.messages().text("sohbetkontrol.temizlendi", "yetkili", by.name));
        return done(by, "sohbetkontrol.temizledin");
    }

    /** Ceza menusunden bir basamak. */
    public Result apply(Actor by, String name, Penalties.Step step, String reason) {
        switch (step.kind) {
            case BAN:
                return ban(by, name, step.ms, reason);
            case MUTE:
                return mute(by, name, step.ms, reason);
            case KICK:
                return kick(by, name, reason);
            default: {
                // Uyari komutu yonetime ozeldir; menuyu kullanan moderator yonetimi uyaramaz
                Result no = blocked(by, name, find(name));
                return no != null ? no : warn(by, name, reason);
            }
        }
    }

    /** Cevrimici yetkiliyi gizler ya da gosterir. @param on null: tersine cevir */
    public Result vanish(Actor by, String name, Boolean on) {
        Player p = find(name);
        if (p == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        boolean want = on == null ? !plugin.vanish().is(p) : on, self = p.equals(by.sender);
        if (want && !p.hasPermission("roseac.vanish")) {
            return fail("vanish.izni-yok", "oyuncu", p.getName());
        }
        if (!plugin.vanish().set(p, want)) {
            return fail(want ? "vanish.zaten-gizli" : "vanish.zaten-acik", "oyuncu", p.getName());
        }
        if (!self) {
            plugin.messages().send(p, want ? "vanish.acildi" : "vanish.kapandi");
        }
        if (plugin.vanishRules().tellStaff()) {
            String text = plugin.messages().text(want ? "vanish.haber-acik" : "vanish.haber-kapali", "oyuncu", p.getName());
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (!o.equals(p) && !o.equals(by.sender) && o.hasPermission("roseac.vanish.gor")) {
                    o.sendMessage(text);
                }
            }
        }
        if (self) {
            plugin.getLogger().info(p.getName() + (want ? " vanish'e geçti" : " vanish'ten çıktı"));
            return new Result(true, plugin.messages().text(want ? "vanish.acildi" : "vanish.kapandi"));
        }
        return done(by, want ? "vanish.baskasi-acik" : "vanish.baskasi-kapali", "oyuncu", p.getName());
    }

    private void dispatch(List<String> commands, Actor by, String name, String uuid, String reason, long ms) {
        // Sebep en sona: icinde {..} gecerse yeniden acilmasin
        for (String c : commands) {
            String line = c.replaceFirst("^/", "").replace("{oyuncu}", name).replace("{uuid}", uuid).replace("{yetkili}", by.name.replaceAll("[^\\p{L}\\p{N}_.-]", ""))
                    .replace("{sure-kisa}", Punishments.brief(ms)).replace("{sure}", Punishments.format(ms)).replace("{sebep}", reason).replaceAll(" {2,}", " ").trim();
            Sched.later(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line), 1);
        }
    }

    private void report(Actor by, String name, String uuid, String kind, String shown, String reason, String duration, boolean ban) {
        Violations.Record r = new Violations.Record(name, uuid, by.name, duration);
        plugin.log().punishment(r, kind, reason);
        plugin.discord().punishment(r, shown, reason, ban);
    }

    // ------------------------------------------------------------------ digerleri

    /** Oyuncuya ekranda gorunen uyari; sicile islenir. */
    public Result warn(Actor by, String name, String why) {
        Player p = find(name);
        if (p == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        String reason = reason(why);
        plugin.log().punishment(new Violations.Record(p.getName(), p.getUniqueId().toString(), by.name, ""), "uyari", reason);
        Sched.player(plugin, p, () -> {
            p.sendTitle(plugin.messages().text("uyari.baslik"), plugin.messages().text("uyari.alt", "sebep", reason), 5, 80, 15);
            plugin.messages().send(p, "uyari.mesaj", "sebep", reason);
            Compat.sound(p, "block.note_block.bass", 1f, 0.6f);
        });
        plugin.discord().note(p.getName(), "\u26A0\uFE0F Uyarıldı: " + reason + " - " + by.name);
        return done(by, "komut.uyarildi", "oyuncu", p.getName(), "sebep", reason);
    }

    /** Yalnizca yetkililerin gordugu sicil notu. */
    public Result remark(Actor by, String name, String text) {
        if (!valid(name)) {
            return fail("komut.gecersiz", "deger", name);
        }
        if (text == null || text.trim().isEmpty()) {
            return fail("komut.gecersiz", "deger", "not");
        }
        if (!plugin.log().database()) {
            return fail("komut.kayit-kapali");
        }
        Player p = find(name);
        String t = reason(text), shown = p == null ? name : p.getName();
        plugin.log().punishment(new Violations.Record(shown, p == null ? "-" : p.getUniqueId().toString(), by.name, ""), "not", t);
        return done(by, "komut.not-eklendi", "oyuncu", shown, "not", t);
    }

    /** Yanlis uyari: puanlar silinir, oyuncu kisa sure rahat birakilir. */
    public Result clean(Actor by, String name) {
        PlayerData d = data(name);
        if (d == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        Arrays.fill(d.vl, 0);
        d.bypassUntil = Math.max(d.bypassUntil, System.currentTimeMillis() + 600_000L);
        plugin.discord().note(d.name, "\u2705 Temiz işaretlendi - " + by.name);
        return done(by, "komut.temiz", "oyuncu", d.name);
    }

    // ------------------------------------------------------------------ sunucu

    public Result announce(Actor by, String text, boolean title) {
        String t = line(text, 500);
        if (t.isEmpty()) {
            return fail("komut.gecersiz", "deger", "mesaj");
        }
        Compat.broadcast(plugin.messages().text("duyuru.mesaj", "mesaj", Messages.color(t)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (title) {
                p.sendTitle(plugin.messages().text("duyuru.baslik"), Messages.color(t), 10, 80, 20);
            }
            Compat.sound(p, "block.note_block.pling", 0.6f, 1.2f);
        }
        return done(by, "komut.duyuruldu", "adet", Bukkit.getOnlinePlayers().size());
    }

    public Result tell(Actor by, String name, String text) {
        Player p = find(name);
        if (p == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        String t = line(text, 300);
        if (t.isEmpty()) {
            return fail("komut.gecersiz", "deger", "mesaj");
        }
        plugin.messages().send(p, "duyuru.ozel", "yetkili", by.name, "mesaj", Messages.color(t));
        Sched.player(plugin, p, () -> Compat.sound(p, "entity.experience_orb.pickup", 0.7f, 1f));
        return done(by, "komut.mesaj-gitti", "oyuncu", p.getName(), "mesaj", ChatColor.stripColor(Messages.color(t)));
    }

    /** Tek satir; oyuncu renk kodu kullanabilir. */
    private static String line(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    public Result maintenance(Actor by, boolean on, String why) {
        if (on == plugin.gate().closed()) {
            return fail(on ? "bakim.zaten-acik" : "bakim.zaten-kapali");
        }
        int kicked = plugin.gate().maintenance(on, line(why, 200));
        return done(by, on ? "bakim.acildi" : "bakim.kapandi", "adet", kicked, "sebep", plugin.gate().reason());
    }

    /** @param ms 0 = yeniden girebilsinler */
    public Result newcomers(Actor by, long ms) {
        plugin.gate().stopNewcomers(ms);
        return ms > 0 ? done(by, "bakim.yeni-durdu", "sure", Punishments.format(ms)) : done(by, "bakim.yeni-serbest");
    }

    public Result shutdown(Actor by, int seconds, boolean restart, String why) {
        plugin.countdown().start(seconds, restart, line(why, 200));
        return done(by, restart ? "kapatma.basladi-yeniden" : "kapatma.basladi", "sure", Countdown.time(seconds));
    }

    /** Savastan cikarir. @param name oyuncu ya da hepsi */
    public Result peace(Actor by, String name) {
        if (name.equalsIgnoreCase("hepsi")) {
            return done(by, "savas.bitirildi-hepsi", "adet", plugin.fights().stopAll());
        }
        Player p = Bukkit.getPlayerExact(name);
        if (p == null || !plugin.fights().stop(p.getUniqueId())) {
            return fail("savas.savasta-degil", "oyuncu", p == null ? name : p.getName());
        }
        return done(by, "savas.bitirildi", "oyuncu", p.getName());
    }

    public Result cancelShutdown(Actor by) {
        if (!plugin.countdown().cancel()) {
            return fail("kapatma.yok");
        }
        Compat.broadcast(plugin.messages().text("kapatma.iptal"));
        return done(by, "kapatma.iptal-edildi");
    }

    @SuppressWarnings("deprecation")
    public Result whitelist(Actor by, String name, boolean add) {
        if (!valid(name)) {
            return fail("komut.gecersiz", "deger", name);
        }
        OfflinePlayer p = Bukkit.getOfflinePlayer(name);
        if (p.isWhitelisted() == add) {
            return fail(add ? "beyazliste.zaten-var" : "beyazliste.zaten-yok", "oyuncu", name);
        }
        p.setWhitelisted(add);
        return done(by, add ? "beyazliste.eklendi" : "beyazliste.cikarildi", "oyuncu", name);
    }

    public Result whitelist(Actor by, boolean on) {
        Bukkit.setWhitelist(on);
        return done(by, on ? "beyazliste.acildi" : "beyazliste.kapandi");
    }

    /** Izinsiz verilen OP geri alinir. */
    public Result deop(Actor by, String name) {
        for (OfflinePlayer o : Bukkit.getOperators()) {
            if (name.equalsIgnoreCase(o.getName()) || name.equalsIgnoreCase(o.getUniqueId().toString())) {
                o.setOp(false);
                return done(by, "komut.op-alindi", "oyuncu", o.getName() == null ? name : o.getName());
            }
        }
        return fail("komut.op-degil", "oyuncu", name);
    }

    private PlayerData data(String name) {
        Player p = find(name);
        return p == null ? null : plugin.data(p);
    }

    public Result freeze(Actor by, String name) {
        PlayerData d = data(name);
        if (d == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        if (!by.top && d.player.hasPermission("roseac.admin")) {
            return fail("komut.korumali", "oyuncu", d.name);
        }
        boolean frozen = !d.frozen;
        Sched.player(plugin, d.player, () -> {
            // Havada dondurulan oyuncuyu sunucu "ucuyor" diye atmasin: son durdugu zemine alinir
            Location at = d.player.getLocation();
            d.frozenAt = !d.player.isOnGround() && d.safe != null && d.safe.getWorld() == at.getWorld() && d.safe.distanceSquared(at) < 400 ? d.safe.clone() : at;
            d.frozen = frozen;
            if (frozen) {
                plugin.messages().send(d.player, "dondurma.mesaj");
            }
        });
        plugin.discord().note(d.name, (frozen ? "\u2744\uFE0F Donduruldu" : "Çözüldü") + " - " + by.name);
        return done(by, frozen ? "komut.donduruldu" : "komut.cozuldu", "oyuncu", d.name);
    }

    public Result reset(Actor by, String name) {
        PlayerData d = data(name);
        if (d == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        Arrays.fill(d.vl, 0);
        Arrays.fill(d.flags, 0);
        return done(by, "komut.sifirlandi", "oyuncu", d.name);
    }

    /** @param ms 0 = muafiyeti bitir */
    public Result exempt(Actor by, String name, long ms) {
        PlayerData d = data(name);
        if (d == null) {
            return fail("komut.oyuncu-yok", "oyuncu", name);
        }
        d.bypassUntil = ms <= 0 ? 0 : System.currentTimeMillis() + ms;
        return ms <= 0 ? done(by, "komut.muaf-bitti", "oyuncu", d.name) : done(by, "komut.muaf", "oyuncu", d.name, "sure", Punishments.format(ms));
    }

    /** Eslenen hesap hile kontrolu yapabilir mi; cevrimdisi yetkililerden yalniz OP olanlar bilinir. */
    public boolean controls(UUID id) {
        Player p = Bukkit.getPlayer(id);
        return p != null ? p.hasPermission("roseac.kontrol") : rank(id) == 2;
    }

    /** Eslenen hesabin yetkisi: 2 yonetim, 1 izleme, 0 yok. Cevrimdisi yetkililerden yalniz OP olanlar bilinir. */
    public int rank(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            return p.hasPermission("roseac.admin") ? 2 : p.hasPermission("roseac.izle") ? 1 : 0;
        }
        return Bukkit.getOperators().stream().anyMatch(o -> id.equals(o.getUniqueId())) ? 2 : 0;
    }
}
