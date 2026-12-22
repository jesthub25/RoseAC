package org.jestron.roseac.violation;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.data.PlayerData;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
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

        public Actor(CommandSender sender) {
            this.name = sender.getName();
            this.sender = sender;
            this.top = true;
        }

        public Actor(String discordName, boolean top) {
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
        if (by.sender == null) {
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

    /** @param ms 0 = suresiz */
    @SuppressWarnings("deprecation")
    public Result ban(Actor by, String wanted, long ms, String why) {
        Player p = find(wanted);
        Result no = blocked(by, wanted, p);
        if (no != null) {
            return no;
        }
        String name = p == null ? wanted : p.getName(), reason = reason(why), duration = Punishments.format(ms);
        String uuid = p == null ? "-" : p.getUniqueId().toString();
        List<String> commands = plugin.punishments().banCommands;
        if (commands.isEmpty()) {
            BanEntry e = Bukkit.getBanList(BanList.Type.NAME).addBan(name, reason, ms > 0 ? new Date(System.currentTimeMillis() + ms) : null, by.name);
            if (e == null) {
                return fail("komut.taninmiyor", "oyuncu", name);
            }
            if (p != null) {
                String text = plugin.messages().text("ban.mesaj", "sebep", reason, "sure", duration, "kontrol", "", "oyuncu", name);
                Sched.player(plugin, p, () -> p.kickPlayer(text));
            }
        } else {
            dispatch(commands, by, name, uuid, reason, ms);
        }
        plugin.punisher().forget(name);
        report(by, name, uuid, "yetkili-ban", "yasaklandı", reason, duration, true);
        return done(by, "komut.yasaklandi", "oyuncu", name, "sure", duration, "sebep", reason);
    }

    @SuppressWarnings("deprecation")
    public Result unban(Actor by, String name) {
        if (!valid(name)) {
            return fail("komut.gecersiz", "deger", name);
        }
        boolean waiting = plugin.punisher().forget(name), commands = !plugin.punishments().unbanCommands.isEmpty();
        BanList list = Bukkit.getBanList(BanList.Type.NAME);
        boolean banned = list.isBanned(name);
        if (banned) {
            list.pardon(name);
        }
        if (commands) {
            dispatch(plugin.punishments().unbanCommands, by, name, "-", "", 0);
        } else if (!banned && !waiting) {
            return fail("komut.yasakli-degil", "oyuncu", name);
        }
        return done(by, "komut.affedildi", "oyuncu", name);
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

    /** Eslenen hesabin yetkisi: 2 yonetim, 1 izleme, 0 yok. Cevrimdisi yetkililerden yalniz OP olanlar bilinir. */
    public int rank(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            return p.hasPermission("roseac.admin") ? 2 : p.hasPermission("roseac.izle") ? 1 : 0;
        }
        return Bukkit.getOperators().stream().anyMatch(o -> id.equals(o.getUniqueId())) ? 2 : 0;
    }
}
