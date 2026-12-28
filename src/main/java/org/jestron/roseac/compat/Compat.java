package org.jestron.roseac.compat;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.lang.reflect.Method;
import java.util.UUID;

/** Surumden surume adi veya turu degisen API parcalari. */
public final class Compat {

    public static final Attribute SPEED = attribute("MOVEMENT_SPEED", "GENERIC_MOVEMENT_SPEED");
    public static final Attribute JUMP = attribute("JUMP_STRENGTH", "GENERIC_JUMP_STRENGTH");
    public static final Attribute GRAVITY = attribute("GRAVITY", "GENERIC_GRAVITY");
    public static final Attribute STEP = attribute("STEP_HEIGHT", "GENERIC_STEP_HEIGHT");
    public static final Attribute SNEAK = attribute("SNEAKING_SPEED", "PLAYER_SNEAKING_SPEED");
    public static final Attribute SCALE = attribute("SCALE", "GENERIC_SCALE");
    public static final Attribute WATER = attribute("WATER_MOVEMENT_EFFICIENCY", "GENERIC_WATER_MOVEMENT_EFFICIENCY");
    public static final Attribute ENTITY_RANGE = attribute("ENTITY_INTERACTION_RANGE", "PLAYER_ENTITY_INTERACTION_RANGE");
    public static final Attribute BLOCK_RANGE = attribute("BLOCK_INTERACTION_RANGE", "PLAYER_BLOCK_INTERACTION_RANGE");

    public static final Attribute ATTACK_SPEED = attribute("ATTACK_SPEED", "GENERIC_ATTACK_SPEED");

    public static final PotionEffectType JUMP_BOOST = effect("JUMP_BOOST", "JUMP");
    public static final PotionEffectType LEVITATION = effect("LEVITATION");
    public static final PotionEffectType SLOW_FALLING = effect("SLOW_FALLING");
    public static final PotionEffectType DOLPHINS_GRACE = effect("DOLPHINS_GRACE");
    /** 1.20.5+: agda daha az yavaslatir. */
    public static final PotionEffectType WEAVING = effect("WEAVING");

    public static final Enchantment DEPTH_STRIDER = enchant("depth_strider");
    public static final Enchantment SWIFT_SNEAK = enchant("swift_sneak");

    private static final Method BREAK_SPEED = method(Block.class, "getBreakSpeed", Player.class);
    private static final Method COLLISION_SHAPE = method(Block.class, "getCollisionShape");
    private static final Method BRAND = method(Player.class, "getClientBrandName");
    private static final Method PING = method(Player.class, "getPing");
    private static final Method ENTRY_REMOVE = method(BanEntry.class, "remove");
    private static final Method STOPPING = method(Bukkit.class, "isStopping");
    private static final Method OFFLINE_CACHED = method(Bukkit.class, "getOfflinePlayerIfCached", String.class);
    private static final Method SET_KILLER = method(org.bukkit.entity.LivingEntity.class, "setKiller", Player.class);
    private static final Method TELEPORT_ASYNC = method(org.bukkit.entity.Entity.class, "teleportAsync", org.bukkit.Location.class);

    private static Object via;
    private static Method viaVersion;
    private static boolean viaReady;
    private static Object floodgate;
    private static Method isFloodgate;
    private static boolean floodgateReady;

    private Compat() {
    }

    private static Method method(Class<?> c, String name, Class<?>... args) {
        try {
            return c.getMethod(name, args);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static Attribute attribute(String... names) {
        for (String n : names) {
            try {
                return (Attribute) Attribute.class.getField(n).get(null);
            } catch (ReflectiveOperationException | ClassCastException ignored) {
                // Bu surumde baska adla ya da hic yok
            }
        }
        return null;
    }

    private static PotionEffectType effect(String... names) {
        for (String n : names) {
            try {
                Object o = PotionEffectType.class.getField(n).get(null);
                if (o != null) {
                    return (PotionEffectType) o;
                }
            } catch (ReflectiveOperationException ignored) {
                // Diger ad denenir
            }
            PotionEffectType t = PotionEffectType.getByName(n);
            if (t != null) {
                return t;
            }
        }
        return null;
    }

    private static Enchantment enchant(String key) {
        try {
            return Enchantment.getByKey(NamespacedKey.minecraft(key));
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static double attribute(Player p, Attribute a, double fallback) {
        if (a == null) {
            return fallback;
        }
        AttributeInstance i = p.getAttribute(a);
        return i == null ? fallback : i.getValue();
    }

    private static Object rangeType;
    private static java.lang.reflect.Method rangeData;
    private static java.lang.reflect.Method rangeMost;

    static {
        try {
            // Paper 1.21.11+: esyaya ozel vurus menzili (attack_range); eklentilerin uzun menzilli silahlari
            rangeType = Class.forName("io.papermc.paper.datacomponent.DataComponentTypes").getField("ATTACK_RANGE").get(null);
            rangeData = ItemStack.class.getMethod("getData", Class.forName("io.papermc.paper.datacomponent.DataComponentType$Valued"));
            rangeMost = Class.forName("io.papermc.paper.datacomponent.item.AttackRange").getMethod("maxReach");
        } catch (ReflectiveOperationException | LinkageError e) {
            rangeMost = null;
        }
    }

    private static java.lang.reflect.Method written;
    private static final java.util.regex.Pattern REACH = java.util.regex.Pattern.compile("attack_range=\\{[^}]*max_reach:([0-9.]+)");

    static {
        try {
            // Spigot'ta esya bileseni okuma arayuzu yok; ozellikler yazi olarak alinir
            written = Class.forName("org.bukkit.inventory.meta.ItemMeta").getMethod("getAsComponentString");
        } catch (ReflectiveOperationException e) {
            written = null;
        }
    }

    private static double writtenRange(ItemStack item) {
        if (written == null || item == null || !item.hasItemMeta()) {
            return 0;
        }
        try {
            return reach(String.valueOf(written.invoke(item.getItemMeta())));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    static double reach(String components) {
        java.util.regex.Matcher m = REACH.matcher(components);
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    /** Eldeki esyanin kendi vurus menzili; yoksa 0. */
    public static double attackRange(Player p) {
        if (rangeMost == null) {
            return writtenRange(p.getInventory().getItemInMainHand());
        }
        try {
            Object r = rangeData.invoke(p.getInventory().getItemInMainHand(), rangeType);
            return r == null ? 0 : ((Number) rangeMost.invoke(r)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }

    /** Efekt gucu + 1; yoksa 0. */
    public static int amplifier(Player p, PotionEffectType t) {
        if (t == null) {
            return 0;
        }
        if (!p.hasPotionEffect(t)) {
            return 0;
        }
        PotionEffect e = p.getPotionEffect(t);
        return e == null ? 0 : e.getAmplifier() + 1;
    }

    public static int enchantLevel(ItemStack item, Enchantment e) {
        return item == null || e == null || item.getType() == Material.AIR ? 0 : item.getEnchantmentLevel(e);
    }

    /** Tik basina kirma ilerlemesi (0..1+); olculemiyorsa -1. */
    public static float breakSpeed(Block block, Player p) {
        if (BREAK_SPEED != null) {
            try {
                return (Float) BREAK_SPEED.invoke(block, p);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return -1;
            }
        }
        return NmsBreak.speed(block, p);
    }

    public static boolean hasShapeApi() {
        return COLLISION_SHAPE != null;
    }

    public static Object collisionShape(Block b) throws ReflectiveOperationException {
        return COLLISION_SHAPE.invoke(b);
    }

    public static String brand(Player p) {
        if (BRAND != null) {
            try {
                return (String) BRAND.invoke(p);
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }
        return null;
    }

    public static int ping(Player p) {
        if (PING != null) {
            try {
                return (Integer) PING.invoke(p);
            } catch (ReflectiveOperationException e) {
                return -1;
            }
        }
        return -1;
    }

    /** Herkese ve konsola ileti. Bukkit'in kendi duyurusu Folia'da oyunculara ulasmiyor. */
    public static void broadcast(String message) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    /** Sunucu kapaniyor mu; yazilim soylemiyorsa false. */
    public static boolean stopping() {
        try {
            return STOPPING != null && (Boolean) STOPPING.invoke(null);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** Sunucunun yasak listesinden bir kaydi siler; 1.20'den beri kayit kendini kimligiyle siler. */
    @SuppressWarnings({"deprecation", "rawtypes"})
    public static void pardon(BanList list, BanEntry e) {
        if (ENTRY_REMOVE != null) {
            try {
                ENTRY_REMOVE.invoke(e);
                return;
            } catch (ReflectiveOperationException ignored) {
                // Adiyla silinir
            }
        }
        list.pardon(String.valueOf(e.getTarget()));
    }

    /** Daha once girmis oyuncunun kimligi; bilinmiyorsa null. Mojang'a sorup sunucuyu bekletmez, bu yuzden yalniz Paper'da bilinir. */
    public static UUID cachedId(String name) {
        if (OFFLINE_CACHED == null) {
            return null;
        }
        try {
            OfflinePlayer p = (OfflinePlayer) OFFLINE_CACHED.invoke(null, name);
            return p == null ? null : p.getUniqueId();
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Oyuncu kaydi sorulabiliyor mu (Paper). */
    public static boolean knowsPlayers() {
        return OFFLINE_CACHED != null;
    }

    /** Birazdan olecek oyuncunun katilini yazar (Paper); Spigot'ta son 5 saniyede vuran zaten yazilidir. */
    public static void killer(Player p, Player by) {
        if (SET_KILLER != null) {
            try {
                SET_KILLER.invoke(p, by);
            } catch (ReflectiveOperationException ignored) {
                // Katil yazilmadan olur
            }
        }
    }

    public static void teleport(Player p, org.bukkit.Location to) {
        if (Sched.FOLIA && TELEPORT_ASYNC != null) {
            try {
                TELEPORT_ASYNC.invoke(p, to);
                return;
            } catch (ReflectiveOperationException e) {
                return;
            }
        }
        p.teleport(to);
    }

    /** Parlayan esya icin zararsiz bir buyu; adi 1.20.5'te degisti. */
    public static final Enchantment GLOW = enchant("unbreaking");

    public static void sound(Player p, String key, float volume, float pitch) {
        if (key == null || key.isEmpty()) {
            return;
        }
        p.playSound(p.getLocation(), key, volume, pitch);
    }

    /** ViaVersion varsa oyuncunun gercek surumu, yoksa sunucununki. */
    public static int protocol(UUID id) {
        if (!viaReady) {
            viaReady = true;
            try {
                if (Bukkit.getPluginManager().getPlugin("ViaVersion") != null) {
                    Class<?> c = Class.forName("com.viaversion.viaversion.api.Via");
                    via = c.getMethod("getAPI").invoke(null);
                    viaVersion = Class.forName("com.viaversion.viaversion.api.ViaAPI").getMethod("getPlayerVersion", UUID.class);
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                via = null;
            }
        }
        if (via != null) {
            try {
                int v = (Integer) viaVersion.invoke(via, id);
                if (v > 0) {
                    return v;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Sunucu surumu kullanilir
            }
        }
        return ServerVersion.protocol();
    }

    /**
     * ViaBackwards'in 1.17 oncesi istemcilere gecikme paketini tasimasini ister. Eklentiler etkinlesmeden once cagrilmali;
     * olmazsa o oyuncularda gecikme sureden kestirilir.
     */
    public static void askViaForPings() {
        System.setProperty("com.viaversion.handlePingsAsInvAcknowledgements", "true");
    }

    private static Boolean hidden;

    /** Sunucu bir vekilin (BungeeCord, Velocity) arkasinda ve oyuncunun gercek surumu buradan ogrenilemiyor. */
    public static boolean versionHidden() {
        if (hidden == null) {
            hidden = Bukkit.getPluginManager().getPlugin("ViaVersion") == null && (yaml("spigot.yml").getBoolean("settings.bungeecord")
                    || yaml("paper.yml").getBoolean("settings.velocity-support.enabled") || yaml("config/paper-global.yml").getBoolean("proxies.velocity.enabled"));
        }
        return hidden;
    }

    private static YamlConfiguration yaml(String file) {
        File f = new File(file);
        return f.isFile() ? YamlConfiguration.loadConfiguration(f) : new YamlConfiguration();
    }

    /** Bedrock (Geyser/Floodgate) oyuncusu mu. */
    public static boolean bedrock(Player p) {
        if (p.getUniqueId().getMostSignificantBits() == 0) {
            return true;
        }
        if (!floodgateReady) {
            floodgateReady = true;
            try {
                if (Bukkit.getPluginManager().getPlugin("floodgate") != null) {
                    Class<?> c = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                    floodgate = c.getMethod("getInstance").invoke(null);
                    isFloodgate = c.getMethod("isFloodgatePlayer", UUID.class);
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                floodgate = null;
            }
        }
        if (floodgate != null) {
            try {
                return (Boolean) isFloodgate.invoke(floodgate, p.getUniqueId());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return false;
            }
        }
        return false;
    }

}
