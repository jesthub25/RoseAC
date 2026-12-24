package org.jestron.roseac.command;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.Plugin;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.BanRules.Take;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ayara gore acilan komutlar: /ban, /unban, /vanish ve benzerleri. Baska eklentide de bulunabildikleri icin plugin.yml'de durmazlar;
 * hazir oyunun ve Essentials gibi genel eklentilerin ayni adli komutlarinin yerine gecer, ban ve vanish eklentilerine karismaz.
 */
public final class Commands {

    /** Takma ad -> asil komut. */
    public static final Map<String, String> BANS = new LinkedHashMap<>();
    public static final Map<String, String> VANISH = new LinkedHashMap<>();
    public static final Map<String, String> MUTES = new LinkedHashMap<>();
    private static final List<String> MUTE_PLUGINS = Arrays.asList("MutePlugin", "LiteBans", "AdvancedBan", "BanManager", "LibertyBans", "MaxBansPlus", "MaxBans", "UltraBans", "NextGenBans", "UltraPunishments");
    private static final List<String> BAN_PLUGINS = Arrays.asList("LiteBans", "AdvancedBan", "BanManager", "LibertyBans", "MaxBansPlus", "MaxBans", "BanSystem", "UltraBans", "NextGenBans");
    private static final List<String> VANISH_PLUGINS = Arrays.asList("SuperVanish", "PremiumVanish", "VelocityVanish", "VanishNoPacket", "SayanVanish", "AdvancedVanish");

    static {
        BANS.put("ban", "ban");
        BANS.put("tempban", "ban");
        BANS.put("yasakla", "ban");
        BANS.put("unban", "unban");
        BANS.put("pardon", "unban");
        BANS.put("banip", "banip");
        BANS.put("ban-ip", "banip");
        BANS.put("ipban", "banip");
        BANS.put("unbanip", "unban");
        BANS.put("pardon-ip", "unban");
        BANS.put("banlar", "banlar");
        BANS.put("banlist", "banlar");
        BANS.put("bansorgu", "bansorgu");
        BANS.put("baninfo", "bansorgu");
        VANISH.put("vanish", "vanish");
        VANISH.put("v", "vanish");
        for (String s : new String[]{"mute", "tempmute", "sustur"}) {
            MUTES.put(s, "mute");
        }
        MUTES.put("unmute", "unmute");
        MUTES.put("mutesebep", "mutesebep");
        MUTES.put("muteinfo", "mutesebep");
        MUTES.put("muteler", "muteler");
        MUTES.put("mutelist", "muteler");
    }

    /** Komut haritasina konan komut. */
    private static final class Own extends Command implements PluginIdentifiableCommand {

        private final RoseAC plugin;
        private final TabExecutor to;
        private final Command shown;

        Own(RoseAC plugin, String label, String name, String permission, TabExecutor to) {
            super(label);
            this.plugin = plugin;
            this.to = to;
            this.shown = label.equals(name) ? this : new Command(name) {
                @Override
                public boolean execute(CommandSender s, String l, String[] a) {
                    return false;
                }
            };
            setPermission(permission);
            setDescription("RoseAC " + name);
            setUsage("/" + label);
        }

        @Override
        public Plugin getPlugin() {
            return plugin;
        }

        @Override
        public boolean execute(CommandSender s, String label, String[] a) {
            if (!plugin.isEnabled()) {
                return false;
            }
            if (!testPermissionSilent(s)) {
                plugin.messages().send(s, "komut.izin-yok");
                return true;
            }
            return to.onCommand(s, shown, label, a);
        }

        @Override
        public List<String> tabComplete(CommandSender s, String label, String[] a) {
            return complete(s, label, a);
        }

        @Override
        public List<String> tabComplete(CommandSender s, String label, String[] a, Location at) {
            return complete(s, label, a);
        }

        private List<String> complete(CommandSender s, String label, String[] a) {
            List<String> out = plugin.isEnabled() && testPermissionSilent(s) ? to.onTabComplete(s, shown, label, a) : null;
            return out == null ? Collections.emptyList() : out;
        }
    }

    private final RoseAC plugin;
    private final CommandMap map;
    private final Map<String, Command> known;
    private final Map<String, Own> mine = new LinkedHashMap<>();

    public Commands(RoseAC plugin) {
        this.plugin = plugin;
        CommandMap m = null;
        Map<String, Command> k = null;
        try {
            m = (CommandMap) Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            k = known(m);
        } catch (ReflectiveOperationException | RuntimeException e) {
            plugin.getLogger().warning("Komut listesine ulaşılamadı; /ban ve /vanish yerine /roseac ban ve /roseac vanish kullan: " + e);
        }
        map = m;
        known = k;
        BanCommand ban = new BanCommand(plugin);
        VanishCommand vanish = new VanishCommand(plugin);
        BANS.forEach((label, name) -> mine.put(label, new Own(plugin, label, name, "roseac.ban", ban)));
        MuteCommand mute = new MuteCommand(plugin);
        MUTES.forEach((label, name) -> mine.put(label, new Own(plugin, label, name, "roseac.mute", mute)));
        VANISH.forEach((label, name) -> mine.put(label, new Own(plugin, label, name, "roseac.vanish", vanish)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Command> known(CommandMap m) throws ReflectiveOperationException {
        try {
            return (Map<String, Command>) m.getClass().getMethod("getKnownCommands").invoke(m);
        } catch (NoSuchMethodException e) {
            Field f = SimpleCommandMap.class.getDeclaredField("knownCommands");
            f.setAccessible(true);
            return (Map<String, Command>) f.get(m);
        }
    }

    private static String present(List<String> plugins) {
        for (String s : plugins) {
            if (Bukkit.getPluginManager().getPlugin(s) != null) {
                return s;
            }
        }
        return null;
    }

    private boolean wanted(Take take, List<String> rivals, boolean elsewhere) {
        return take == Take.EVET || take == Take.OTO && !elsewhere && present(rivals) == null;
    }

    /** Eklenti etkinlesirken: sunucu hazir komutlari sonra ekler ve dolu adlara dokunmaz. */
    public void register() {
        if (map == null) {
            return;
        }
        each((label, on) -> {
            if (on) {
                map.register(label, "roseac", mine.get(label));
            }
        });
    }

    /**
     * Butun eklentiler acildiktan ve ayarlar yenilendikten sonra: istenen adlar alinir, istenmeyenler birakilir.
     *
     * @param tell alinamayanlar konsola yazilsin
     */
    public void settle(boolean tell) {
        if (known == null) {
            return;
        }
        List<String> left = new ArrayList<>();
        boolean[] changed = {false};
        try {
            each((label, on) -> {
                Command now = known.get(label);
                Own own = mine.get(label);
                if (!on) {
                    if (now == own) {
                        known.remove(label);
                        known.remove("roseac:" + label);
                        changed[0] = true;
                        // Hazir oyunun komutu geri gelir
                        Command vanilla = known.get("minecraft:" + label);
                        if (vanilla != null) {
                            known.put(label, vanilla);
                        }
                    }
                } else if (now != own) {
                    known.put(label, own);
                    known.put("roseac:" + label, own);
                    changed[0] = true;
                    if (now instanceof PluginIdentifiableCommand) {
                        left.add("/" + label + " (" + ((PluginIdentifiableCommand) now).getPlugin().getName() + ")");
                    }
                }
            });
        } catch (UnsupportedOperationException e) {
            plugin.getLogger().warning("Bu sunucu komut listesini değiştirtmiyor; /ban ve /vanish yerine /roseac ban ve /roseac vanish kullan.");
        }
        if (tell && !left.isEmpty()) {
            plugin.getLogger().info("Bu komutlar artık RoseAC'nin: " + String.join(", ", left) + ". İstemezsen yasak.yml, vanish.yml ve sohbet.yml > komutlar: hayir");
        }
        String rival = present(BAN_PLUGINS);
        if (tell && rival != null && !plugin.staff().foreign()) {
            plugin.getLogger().info(rival + " bulundu: /ban komutları onda kaldı. RoseAC'nin banları da onda dursun istiyorsan cezalar.yml > yetkili bölümünü doldur,"
                    + " komutlar RoseAC'nin olsun istiyorsan yasak.yml > komutlar: evet yap.");
        }
        if (tell && Bukkit.getPluginManager().getPlugin("MutePlugin") != null) {
            plugin.getLogger().info("MutePlugin bulundu: /mute komutları onda kaldı. Hepsi artık RoseAC'de var; MutePlugin jar'ını silip yeniden başlatınca kayıtları ve kelime listesi kendiliğinden alınır.");
        }
        if (changed[0]) {
            Bukkit.getOnlinePlayers().forEach(p -> Sched.player(plugin, p, p::updateCommands));
        }
    }

    private interface Each {
        void at(String label, boolean on);
    }

    private void each(Each e) {
        boolean bans = wanted(plugin.banRules().commands, BAN_PLUGINS, plugin.staff().foreign()), vanish = wanted(plugin.vanishRules().commands, VANISH_PLUGINS, false);
        BANS.keySet().forEach(l -> e.at(l, bans));
        VANISH.keySet().forEach(l -> e.at(l, vanish));
        boolean mutes = wanted(plugin.chatRules().commands, MUTE_PLUGINS, false);
        MUTES.keySet().forEach(l -> e.at(l, mutes));
    }

    /** Adi verilen komut; hangi eklentinin olursa olsun. Yoksa null. */
    public Command find(String label) {
        return map == null ? null : map.getCommand(label.toLowerCase(Locale.ROOT));
    }
}
