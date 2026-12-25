package org.jestron.roseac.command;

import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.Rose;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.config.Guide;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.gui.HelpMenu;
import org.jestron.roseac.gui.LevelMenu;
import org.jestron.roseac.gui.MainMenu;
import org.jestron.roseac.gui.ProfileMenu;
import org.jestron.roseac.gui.RecordMenu;
import org.jestron.roseac.gui.ReportsMenu;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.ReportTable;
import org.jestron.roseac.violation.Staff;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** /roseac */
public final class RoseCommand implements TabExecutor {

    private static final List<String> SUBS = Arrays.asList("help", "menu", "duzey", "bildirim", "ayrinti", "profil", "gecmis", "git", "izle", "dondur", "at", "ban", "af", "banlar", "bansorgu", "vanish", "mute", "unmute", "mutesebep", "muteler", "sohbet", "ceza", "yetkilikontrol", "vpn", "savas",
            "uyar", "not", "sicil", "raporlar", "temiz", "muaf", "sifirla", "kontrol", "durum", "kayit", "yenile", "bakim", "kapat", "discord", "bagla", "webhook", "bandalgasi",
            "hakkinda", "komutlar");
    private static final List<String> MUTES = Arrays.asList("mute", "unmute", "mutesebep", "muteler");
    private static final List<String> WATCH = Arrays.asList("help", "menu", "duzey", "bildirim", "ayrinti", "profil", "gecmis", "git", "sicil", "raporlar", "durum", "kayit", "bagla",
            "hakkinda", "komutlar");

    private final RoseAC plugin;
    private final BanCommand bans;
    private final VanishCommand vanish;
    private final MuteCommand mutes;
    private final ToolCommand tools;
    private final VpnCommand vpn;
    private final FightCommand fights;

    public RoseCommand(RoseAC plugin) {
        this.plugin = plugin;
        this.bans = new BanCommand(plugin);
        this.vanish = new VanishCommand(plugin);
        this.mutes = new MuteCommand(plugin);
        this.tools = new ToolCommand(plugin);
        this.vpn = new VpnCommand(plugin);
        this.fights = new FightCommand(plugin);
    }

    /** Ingilizce ve Turkce karakterli yazimlar. */
    private static String name(String s) {
        switch (s.toLowerCase(Locale.ROOT)) {
            case "gui":
            case "menü":
                return "menu";
            case "yardim":
            case "yardım":
            case "?":
                return "help";
            case "commands":
                return "komutlar";
            case "düzey":
            case "level":
            case "seviye":
            case "mod":
            case "preset":
                return "duzey";
            case "alerts":
                return "bildirim";
            case "verbose":
            case "ayrıntı":
                return "ayrinti";
            case "profile":
            case "info":
                return "profil";
            case "history":
            case "logs":
            case "log":
            case "geçmiş":
                return "gecmis";
            case "kayıt":
            case "database":
            case "db":
                return "kayit";
            case "tp":
                return "git";
            case "spectate":
            case "spec":
                return "izle";
            case "kick":
                return "at";
            case "yasakla":
                return "ban";
            case "bans":
            case "yasaklar":
                return "banlar";
            case "baninfo":
                return "bansorgu";
            case "v":
                return "vanish";
            case "affet":
            case "unban":
            case "pardon":
                return "af";
            case "link":
            case "bağla":
            case "esle":
            case "eşle":
                return "bagla";
            case "bot":
                return "discord";
            case "warn":
                return "uyar";
            case "note":
                return "not";
            case "reports":
            case "rapor":
                return "raporlar";
            case "bakım":
            case "maintenance":
                return "bakim";
            case "stop":
            case "shutdown":
                return "kapat";
            case "about":
            case "version":
            case "surum":
            case "sürüm":
            case "hakkında":
                return "hakkinda";
            case "freeze":
                return "dondur";
            case "exempt":
                return "muaf";
            case "reset":
            case "sıfırla":
                return "sifirla";
            case "check":
                return "kontrol";
            case "status":
                return "durum";
            case "reload":
                return "yenile";
            case "banwave":
            case "bandalgası":
                return "bandalgasi";
            default:
                return s.toLowerCase(Locale.ROOT);
        }
    }

    private void say(CommandSender to, String key, Object... args) {
        plugin.messages().send(to, key, args);
    }

    @Override
    public boolean onCommand(CommandSender s, Command command, String label, String[] a) {
        if (!s.hasPermission("roseac.izle") && !s.hasPermission("roseac.bildirim") && !s.hasPermission("roseac.ban") && !s.hasPermission("roseac.vanish")
                && !s.hasPermission("roseac.mute") && !s.hasPermission("roseac.sohbet") && !s.hasPermission("roseac.ceza") && !s.hasPermission("roseac.karne") && !s.hasPermission("roseac.vpn") && !s.hasPermission("roseac.savas")) {
            say(s, "komut.izin-yok");
            return true;
        }
        String sub = a.length == 0 ? "help" : name(a[0]);
        boolean needsAdmin = SUBS.contains(sub) && !WATCH.contains(sub);
        String need = sub.equals("yetkilikontrol") ? "roseac.karne" : Arrays.asList("ban", "af", "banlar", "bansorgu").contains(sub) ? "roseac.ban" : MUTES.contains(sub) ? "roseac.mute" : Arrays.asList("vanish", "sohbet", "ceza", "yetkilikontrol", "vpn", "savas").contains(sub) ? "roseac." + sub : needsAdmin ? "roseac.admin" : sub.equals("bildirim") || sub.equals("ayrinti") ? "roseac.bildirim" : "roseac.izle";
        if (!SUBS.contains(sub)) {
            sub = "komutlar";
        }
        if (!sub.equals("help") && !sub.equals("komutlar") && !s.hasPermission(need)) {
            say(s, "komut.izin-yok");
            return true;
        }
        switch (sub) {
            case "help":
                if (s instanceof Player) {
                    HelpMenu.show(plugin, (Player) s, a.length > 1 ? a[1] : null);
                } else {
                    say(s, "komut.yardim", "surum", plugin.getDescription().getVersion());
                }
                break;
            case "duzey":
                level(s, a);
                break;
            case "menu":
                if (player(s)) {
                    MainMenu.show(plugin, (Player) s);
                }
                break;
            case "bildirim":
                if (player(s)) {
                    say(s, plugin.alerts().toggle((Player) s) ? "bildirim.acildi" : "bildirim.kapandi");
                }
                break;
            case "ayrinti":
                if (player(s)) {
                    say(s, plugin.alerts().toggleVerbose((Player) s) ? "bildirim.ayrinti-acildi" : "bildirim.ayrinti-kapandi");
                }
                break;
            case "profil":
                profile(s, a);
                break;
            case "gecmis":
                history(s, a);
                break;
            case "git":
                go(s, a);
                break;
            case "izle":
                watch(s, a);
                break;
            case "dondur": {
                PlayerData d = target(s, a, "/roseac dondur <oyuncu>");
                if (d != null) {
                    answer(s, plugin.staff().freeze(new Staff.Actor(s), d.name));
                }
                break;
            }
            case "at":
                if (named(s, a, "/roseac at <oyuncu> [sebep]")) {
                    answer(s, plugin.staff().kick(new Staff.Actor(s), a[1], rest(a, 2)));
                }
                break;
            case "ban":
            case "af":
            case "banlar":
            case "bansorgu":
                bans.run(s, sub.equals("af") ? "unban" : sub, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "mute":
            case "unmute":
            case "mutesebep":
            case "muteler":
                mutes.run(s, sub, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "sohbet":
            case "ceza":
            case "yetkilikontrol":
                tools.run(s, sub, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "vpn":
                vpn.run(s, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "savas":
                fights.run(s, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "vanish":
                vanish.onCommand(s, command, label, Arrays.copyOfRange(a, 1, a.length));
                break;
            case "uyar": {
                PlayerData d = target(s, a, "/roseac uyar <oyuncu> [sebep]");
                if (d != null) {
                    answer(s, plugin.staff().warn(new Staff.Actor(s), d.name, rest(a, 2)));
                }
                break;
            }
            case "not":
                if (named(s, a, "/roseac not <oyuncu> <metin>")) {
                    answer(s, plugin.staff().remark(new Staff.Actor(s), a[1], rest(a, 2)));
                }
                break;
            case "temiz": {
                PlayerData d = target(s, a, "/roseac temiz <oyuncu>");
                if (d != null) {
                    answer(s, plugin.staff().clean(new Staff.Actor(s), d.name));
                }
                break;
            }
            case "sicil":
                if (named(s, a, "/roseac sicil <oyuncu>")) {
                    marks(s, a[1]);
                }
                break;
            case "raporlar":
                reports(s, a);
                break;
            case "bakim":
                maintenance(s, a);
                break;
            case "kapat":
                shutdown(s, a);
                break;
            case "muaf":
                exempt(s, a);
                break;
            case "sifirla": {
                PlayerData d = target(s, a, "/roseac sifirla <oyuncu>");
                if (d != null) {
                    answer(s, plugin.staff().reset(new Staff.Actor(s), d.name));
                }
                break;
            }
            case "kontrol":
                check(s, a);
                break;
            case "durum":
                for (String l : plugin.messages().lines("menu.durum", "duzey", LevelMenu.title(plugin, plugin.checks().level), "tps", String.format(Locale.ROOT, "%.1f", plugin.health().tps()),
                        "yuk", String.format(Locale.ROOT, "%.3f", plugin.health().load()), "oyuncu", plugin.all().size(),
                        "isaret", plugin.violations().total.get(), "ceza", plugin.punisher().total.get())) {
                    s.sendMessage(l);
                }
                if (PlayerData.measured() != null) {
                    s.sendMessage(PlayerData.measured());
                }
                break;
            case "kayit":
                records(s);
                break;
            case "yenile":
                if (plugin.reload()) {
                    say(s, "komut.yenilendi", "adet", plugin.activeChecks());
                } else {
                    say(s, "komut.hata");
                }
                break;
            case "discord":
                discord(s, a);
                break;
            case "webhook":
                say(s, plugin.discord().test() ? "discord.denendi" : "komut.webhook-kapali");
                break;
            case "bagla":
                link(s, a);
                break;
            case "hakkinda":
                Rose.about(plugin, s);
                break;
            case "bandalgasi":
                s.sendMessage(plugin.messages().text("onek") + plugin.punisher().flushWave());
                break;
            default:
                say(s, "komut.yardim", "surum", plugin.getDescription().getVersion());
                break;
        }
        return true;
    }

    private void level(CommandSender s, String[] a) {
        if (a.length < 2) {
            if (s instanceof Player) {
                LevelMenu.show(plugin, (Player) s);
                return;
            }
            for (Checks c : plugin.levels().values()) {
                say(s, c.level.equals(plugin.checks().level) ? "duzey.satir-secili" : "duzey.satir", "duzey", c.level, "aciklama", c.about);
            }
            return;
        }
        if (!s.hasPermission("roseac.admin")) {
            say(s, "komut.izin-yok");
            return;
        }
        boolean reset = a[1].equalsIgnoreCase("sifirla") || a[1].equalsIgnoreCase("sıfırla") || a[1].equalsIgnoreCase("reset");
        String n = Checks.name(reset ? a.length > 2 ? a[2] : plugin.checks().level : a[1]);
        if (reset ? !Checks.BUILTIN.contains(n) : !plugin.levels().containsKey(n)) {
            say(s, "duzey.yok", "duzey", reset && a.length > 2 ? a[2] : a[1], "duzeyler", String.join(", ", reset ? Checks.BUILTIN : plugin.levels().keySet()));
            return;
        }
        try {
            if (reset) {
                plugin.resetLevel(n);
                say(s, "duzey.sifirlandi", "duzey", LevelMenu.title(plugin, n));
            } else {
                plugin.level(n);
                String text = plugin.messages().text("duzey.degisti", "duzey", LevelMenu.title(plugin, n), "oyuncu", s.getName());
                plugin.alerts().staff(text);
                if (s instanceof Player && !plugin.alerts().enabled((Player) s)) {
                    s.sendMessage(text);
                }
            }
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().warning("Düzey değiştirilemedi: " + e.getMessage());
            say(s, "komut.hata");
        }
    }

    private boolean player(CommandSender s) {
        if (s instanceof Player) {
            return true;
        }
        say(s, "komut.yalniz-oyuncu");
        return false;
    }

    private PlayerData target(CommandSender s, String[] a, String usage) {
        if (a.length < 2) {
            say(s, "komut.kullanim", "kullanim", usage);
            return null;
        }
        Player p = Bukkit.getPlayerExact(a[1]);
        if (p == null) {
            p = Bukkit.getPlayer(a[1]);
        }
        PlayerData d = p == null ? null : plugin.data(p);
        if (d == null) {
            say(s, "komut.oyuncu-yok", "oyuncu", a[1]);
        }
        return d;
    }

    private void profile(CommandSender s, String[] a) {
        PlayerData d = target(s, a, "/roseac profil <oyuncu>");
        if (d == null) {
            return;
        }
        if (s instanceof Player) {
            ProfileMenu.show(plugin, (Player) s, d);
            return;
        }
        s.sendMessage(d.name + " | VL " + Alerts.number(d.totalVl()) + " | ping " + d.ping() + " (" + Math.round(Math.max(0, d.transactionPing)) + ") | "
                + ClientName.of(d.protocol) + " | " + d.brand);
        String trace = d.movement.debug();
        if (trace != null) {
            s.sendMessage(trace);
        }
        for (CheckType t : CheckType.ALL) {
            if (d.flags[t.ordinal()] > 0) {
                s.sendMessage(plugin.messages().text("menu.profil-ihlal", "kontrol", t.display(), "vl", Alerts.number(d.vl[t.ordinal()]), "adet", d.flags[t.ordinal()]));
            }
        }
    }

    /** Kayitlarin omru ve kapladigi yer. */
    private void records(CommandSender s) {
        if (!plugin.log().database()) {
            say(s, "komut.kayit-kapali");
            return;
        }
        plugin.log().stats(r -> {
            if (r == null) {
                say(s, "komut.hata");
                return;
            }
            long keep = plugin.settings().keepViolations, punish = plugin.settings().keepPunishments;
            say(s, "komut.kayit", "sure", keep > 0 ? Punishments.format(keep) : plugin.messages().text("komut.kayit-silinmez"),
                    "ceza-sure", punish > 0 ? Punishments.format(punish) : plugin.messages().text("komut.kayit-silinmez"),
                    "ihlal", r.violations, "ceza", r.punishments, "boyut", String.format(Locale.ROOT, "%.1f", Math.max(0, r.size) / 1024.0),
                    "siradaki", r.next > 0 ? new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(r.next)) : "-");
        });
    }

    /** Oyunda menu acilir; konsola sayfa sayfa yazilir. */
    private void history(CommandSender s, String[] a) {
        if (a.length < 2) {
            say(s, "komut.kullanim", "kullanim", "/roseac gecmis <oyuncu>" + (s instanceof Player ? "" : " [sayfa]"));
            return;
        }
        if (s instanceof Player) {
            RecordMenu.show(plugin, (Player) s, a[1], RecordMenu.Tab.IHLAL);
            return;
        }
        if (!plugin.log().database()) {
            say(s, "komut.kayit-kapali");
            return;
        }
        int page = 1;
        if (a.length > 2) {
            try {
                page = Integer.parseInt(a[2]);
            } catch (NumberFormatException e) {
                say(s, "komut.gecersiz", "deger", a[2]);
                return;
            }
        }
        plugin.log().history(a[1], page, 10, p -> {
            List<String> out = new ArrayList<>();
            if (p.rows.isEmpty()) {
                out.add(plugin.messages().text("komut.gecmis-bos"));
            } else {
                out.add(plugin.messages().text("komut.gecmis-baslik", "oyuncu", a[1], "sayfa", p.page, "toplam", p.pages));
                SimpleDateFormat f = new SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT);
                for (Log.Row r : p.rows) {
                    long gone = plugin.log().expiry(r.time);
                    out.add(plugin.messages().text("komut.gecmis-satir", "silinme", gone > 0 ? plugin.messages().text("komut.gecmis-silinme", "tarih",
                            new SimpleDateFormat("dd.MM HH:mm", Locale.ROOT).format(new Date(gone))) : "", "zaman", f.format(new Date(r.time)), "kontrol", r.check,
                            "vl", Alerts.number(r.vl), "detay", r.detail));
                }
            }
            s.sendMessage(out.toArray(new String[0]));
        });
    }

    private void go(CommandSender s, String[] a) {
        if (!player(s)) {
            return;
        }
        if (a.length < 2) {
            say(s, "komut.kullanim", "kullanim", "/roseac git <oyuncu>");
            return;
        }
        Player p = Bukkit.getPlayerExact(a[1]);
        Location last = p == null ? plugin.alerts().lastPlace(a[1]) : null;
        if (p == null && last == null) {
            p = Bukkit.getPlayer(a[1]);
        }
        Location to = p != null ? p.getLocation() : last;
        if (to == null || to.getWorld() == null) {
            say(s, "komut.oyuncu-yok", "oyuncu", a[1]);
            return;
        }
        Compat.teleport((Player) s, to);
        say(s, p != null ? "komut.gidildi" : "komut.son-konum", "oyuncu", p != null ? p.getName() : a[1], "dunya", to.getWorld().getName(),
                "x", to.getBlockX(), "y", to.getBlockY(), "z", to.getBlockZ(), "ping", p != null && plugin.data(p) != null ? plugin.data(p).ping() : 0);
    }

    private static void answer(CommandSender s, Staff.Result r) {
        s.sendMessage(r.text);
    }

    /** Ad yazildi mi; atma ve banda ad tam yazilmali, benzeri aranmaz. */
    private boolean named(CommandSender s, String[] a, String usage) {
        if (a.length < 2) {
            say(s, "komut.kullanim", "kullanim", usage);
            return false;
        }
        return true;
    }

    private static String rest(String[] a, int from) {
        return a.length <= from ? "" : String.join(" ", Arrays.copyOfRange(a, from, a.length));
    }

    private void marks(CommandSender s, String player) {
        if (s instanceof Player) {
            RecordMenu.show(plugin, (Player) s, player, RecordMenu.Tab.SICIL);
            return;
        }
        if (!plugin.log().database()) {
            say(s, "komut.kayit-kapali");
            return;
        }
        plugin.log().marks(player, 12, all -> {
            if (all.isEmpty()) {
                say(s, "sicil.temiz", "oyuncu", player);
                return;
            }
            say(s, "sicil.baslik", "oyuncu", player);
            SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT);
            for (Log.Mark m : all) {
                say(s, "sicil.satir", "tarih", f.format(new Date(m.time)), "tur", m.kind.replace("yetkili-", ""), "sebep", m.reason, "yetkili", m.by);
            }
        });
    }

    /** raporlar | raporlar haklı|asılsız|üstlen oyuncu */
    private void reports(CommandSender s, String[] a) {
        if (a.length > 2) {
            boolean take = a[1].startsWith("u") || a[1].startsWith("ü"), right = a[1].startsWith("hak");
            if (!take && !right && !a[1].startsWith("as")) {
                say(s, "komut.gecersiz", "deger", a[1]);
            } else if (!s.hasPermission("roseac.admin")) {
                say(s, "komut.izin-yok");
            } else if (take) {
                plugin.reports().claim(a[2], s.getName(), x -> say(s, x == null ? "rapor.raporu-yok" : "rapor.ustlenildi", "oyuncu", x == null ? a[2] : x.name));
            } else {
                plugin.reports().close(a[2], right ? Reports.End.HAKLI : Reports.End.ASILSIZ, s.getName(),
                        x -> say(s, x == null ? "rapor.raporu-yok" : "rapor.kapatildi", "oyuncu", x == null ? a[2] : x.name, "adet", x == null ? 0 : x.count));
            }
            return;
        }
        if (s instanceof Player && s.hasPermission("roseac.rapormenu")) {
            ReportsMenu.show(plugin, (Player) s);
            return;
        }
        plugin.reports().page(0, 15, false, false, p -> {
            if (p == null || p.rows.isEmpty()) {
                say(s, p == null ? "rapor.hata" : "rapor.yok");
                return;
            }
            say(s, "rapor.baslik", "adet", p.total);
            for (ReportTable.Suspect x : p.rows) {
                String by = plugin.reports().by(x.id);
                say(s, "rapor.satir", "oyuncu", x.name, "adet", x.count, "kisi", x.people, "sebep", x.reports.get(0).reason,
                        "inceleyen", by.isEmpty() ? "" : plugin.messages().text("rapor.inceleyen", "yetkili", by));
            }
        });
    }

    private void maintenance(CommandSender s, String[] a) {
        String what = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        boolean on = what.equals("ac") || what.equals("aç") || what.equals("on");
        if (!on && !what.equals("kapat") && !what.equals("off")) {
            say(s, "komut.kullanim", "kullanim", "/roseac bakim <ac|kapat> [sebep]");
            return;
        }
        answer(s, plugin.staff().maintenance(new Staff.Actor(s), on, rest(a, 2)));
    }

    private void shutdown(CommandSender s, String[] a) {
        String t = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (t.equals("iptal") || t.equals("cancel")) {
            answer(s, plugin.staff().cancelShutdown(new Staff.Actor(s)));
            return;
        }
        long ms = Punishments.duration(t);
        if (ms < 1000 || ms > 3_600_000L) {
            say(s, "komut.kullanim", "kullanim", "/roseac kapat <5m|30s|iptal> [yeniden] [sebep]");
            return;
        }
        boolean again = a.length > 2 && a[2].equalsIgnoreCase("yeniden");
        answer(s, plugin.staff().shutdown(new Staff.Actor(s), (int) (ms / 1000), again, rest(a, again ? 3 : 2)));
    }

    private void watch(CommandSender s, String[] a) {
        if (!player(s)) {
            return;
        }
        Player p = (Player) s;
        if (a.length < 2) {
            say(s, plugin.watch().stop(p) ? "komut.izleme-bitti" : "komut.izleme-yok");
            return;
        }
        PlayerData d = target(s, a, "/roseac izle <oyuncu>");
        if (d == null) {
            return;
        }
        if (d.player.equals(p)) {
            say(s, "komut.kendin");
            return;
        }
        plugin.watch().start(p, d.player);
        say(s, "komut.izleniyor", "oyuncu", d.name);
    }

    private void discord(CommandSender s, String[] a) {
        if (a.length > 1 && (a[1].equalsIgnoreCase("dene") || a[1].equalsIgnoreCase("test"))) {
            say(s, plugin.discord().test() ? "discord.denendi" : "komut.webhook-kapali");
            return;
        }
        for (String l : plugin.discord().status()) {
            s.sendMessage(l);
        }
        String invite = plugin.discord().invite();
        if (!invite.isEmpty()) {
            String text = plugin.messages().text("discord.davet", "adres", invite);
            if (s instanceof Player) {
                TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
                c.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, invite));
                ((Player) s).spigot().sendMessage(c);
            } else {
                s.sendMessage(text);
            }
        }
    }

    private void link(CommandSender s, String[] a) {
        if (!player(s)) {
            return;
        }
        Player p = (Player) s;
        if (a.length > 1) {
            try {
                say(s, plugin.discord().unlink(p.getUniqueId()) ? "discord.ayrildi" : "discord.eslesme-yok");
            } catch (IOException e) {
                plugin.getLogger().warning("discord-hesaplar.yml yazılamadı: " + e.getMessage());
                say(s, "komut.hata");
            }
            return;
        }
        String code = plugin.discord().code(p.getUniqueId(), p.getName());
        if (code == null) {
            say(s, "discord.kod-bot-yok");
            return;
        }
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(plugin.messages().text("discord.kod", "kod", code)));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, "/bagla kod:" + code));
        p.spigot().sendMessage(c);
    }

    private void exempt(CommandSender s, String[] a) {
        PlayerData d = target(s, a, "/roseac muaf <oyuncu> <süre|kapat>");
        if (d == null) {
            return;
        }
        String t = a.length > 2 ? a[2] : "10m";
        if (t.equalsIgnoreCase("kapat") || t.equalsIgnoreCase("off")) {
            answer(s, plugin.staff().exempt(new Staff.Actor(s), d.name, 0));
            return;
        }
        long ms = Punishments.duration(t);
        if (ms <= 0) {
            say(s, "komut.gecersiz", "deger", t);
            return;
        }
        answer(s, plugin.staff().exempt(new Staff.Actor(s), d.name, ms));
    }

    private void check(CommandSender s, String[] a) {
        if (a.length < 4) {
            say(s, "komut.kullanim", "kullanim", "/roseac kontrol <Fly-A> <aktif|engelle|seviye|ceza|ceza-vl|bildirim-vl> <değer>");
            return;
        }
        CheckType t = CheckType.find(a[1]);
        if (t == null) {
            say(s, "komut.kontrol-yok", "kontrol", a[1]);
            return;
        }
        String key = a[2].toLowerCase(Locale.ROOT);
        if (!Checks.KEYS.contains(key)) {
            say(s, "komut.gecersiz", "deger", a[2]);
            return;
        }
        try {
            String v = plugin.checks().change(t, key, a[3], plugin.punishments());
            if (v == null) {
                say(s, "komut.gecersiz", "deger", a[3]);
            } else {
                say(s, "komut.degisti", "kontrol", t.display(), "ayar", key, "deger", v);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Düzey dosyası yazılamadı: " + e.getMessage());
            say(s, "komut.hata");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command command, String alias, String[] a) {
        if (!s.hasPermission("roseac.izle")) {
            return a.length == 1 && s.hasPermission("roseac.bildirim") ? Arrays.asList("help", "bildirim", "ayrinti") : Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(s.hasPermission("roseac.admin") ? SUBS : WATCH);
        } else {
            String sub = name(a[0]);
            if (sub.equals("kontrol")) {
                if (a.length == 2) {
                    for (CheckType t : CheckType.ALL) {
                        out.add(t.key());
                    }
                } else if (a.length == 3) {
                    out.addAll(Checks.KEYS);
                } else if (a.length == 4) {
                    String k = a[2].toLowerCase(Locale.ROOT);
                    if (k.equals("aktif") || k.equals("engelle")) {
                        out.addAll(Arrays.asList("true", "false"));
                    } else if (k.equals("seviye")) {
                        out.addAll(Arrays.asList("dusuk", "orta", "yuksek"));
                    } else if (k.equals("ceza")) {
                        out.addAll(plugin.punishments().names());
                    }
                }
            } else if (sub.equals("duzey")) {
                if (a.length == 2) {
                    out.addAll(plugin.levels().keySet());
                    out.add("sifirla");
                } else if (a.length == 3 && a[1].equalsIgnoreCase("sifirla")) {
                    out.addAll(Checks.BUILTIN);
                }
            } else if (sub.equals("help") && a.length == 2) {
                for (Guide.Topic t : plugin.guide().topics) {
                    out.add(t.id);
                }
            } else if (a.length == 2 && Arrays.asList("profil", "gecmis", "git", "izle", "dondur", "at", "uyar", "not", "sicil", "temiz", "muaf", "sifirla").contains(sub)) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (plugin.vanish().sees(s, p)) {
                        out.add(p.getName());
                    }
                }
            } else if (Arrays.asList("ban", "af", "banlar", "bansorgu").contains(sub)) {
                return bans.complete(s, sub.equals("af") ? "unban" : sub, Arrays.copyOfRange(a, 1, a.length));
            } else if (MUTES.contains(sub)) {
                return mutes.complete(s, sub, Arrays.copyOfRange(a, 1, a.length));
            } else if (Arrays.asList("sohbet", "ceza", "yetkilikontrol").contains(sub)) {
                return tools.complete(s, sub, Arrays.copyOfRange(a, 1, a.length));
            } else if (sub.equals("vpn")) {
                return vpn.complete(s, Arrays.copyOfRange(a, 1, a.length));
            } else if (sub.equals("savas")) {
                return fights.complete(s, Arrays.copyOfRange(a, 1, a.length));
            } else if (sub.equals("vanish")) {
                return vanish.onTabComplete(s, command, alias, Arrays.copyOfRange(a, 1, a.length));
            } else if (a.length == 3 && sub.equals("muaf")) {
                out.addAll(Arrays.asList("10m", "1h", "1d", "kapat"));
            } else if (a.length == 2 && sub.equals("bakim")) {
                out.addAll(Arrays.asList("ac", "kapat"));
            } else if (a.length == 2 && sub.equals("kapat")) {
                out.addAll(Arrays.asList("5m", "1m", "30s", "iptal"));
            } else if (a.length == 3 && sub.equals("kapat")) {
                out.add("yeniden");
            } else if (a.length == 2 && sub.equals("raporlar")) {
                out.addAll(Arrays.asList("ustlen", "hakli", "asilsiz"));
            } else if (a.length == 3 && sub.equals("raporlar")) {
                out.addAll(plugin.reports().names());
            } else if (a.length == 2 && sub.equals("discord")) {
                out.add("dene");
            } else if (a.length == 2 && sub.equals("bagla")) {
                out.add("kaldir");
            }
        }
        String typed = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(typed));
        return out;
    }
}
