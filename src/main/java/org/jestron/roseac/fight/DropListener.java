package org.jestron.roseac.fight;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.FightRules;
import org.jestron.roseac.data.PlayerData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Olen oyuncunun esyalarini ayarlanan yaricapa dagitir. Esyalari sunucu birakir, burada yalniz hizlari degisir:
 * mezar, arena ve kayit eklentileri eskisi gibi calisir, esya ne cogalir ne kaybolur.
 */
final class DropListener implements Listener {

    /** Birakmalar olum olayindan hemen sonra, ayni cagrida gelir. */
    private static final long WINDOW = 500_000_000L;
    private static final int DEEP = 4;

    private static final class Death {
        final long time = System.nanoTime();
        final Location at;
        /** Daha dusmemis olanlar. */
        final List<ItemStack> left;
        /** Oyuncu duvarin icinde ya da boslugun ustunde oldu: esyalar buraya alinir; degilse null. */
        Location moved;
        Scatter scatter;

        Death(Location at, Collection<ItemStack> drops) {
            this.at = at;
            this.left = new ArrayList<>();
            for (ItemStack i : drops) {
                if (i != null && i.getType() != Material.AIR) {
                    left.add(i.clone());
                }
            }
        }

        boolean takes(ItemStack s) {
            for (Iterator<ItemStack> i = left.iterator(); i.hasNext(); ) {
                ItemStack x = i.next();
                if (x.getAmount() == s.getAmount() && x.isSimilar(s)) {
                    i.remove();
                    return true;
                }
            }
            return false;
        }
    }

    private final RoseAC plugin;
    private final ConcurrentLinkedDeque<Death> deaths = new ConcurrentLinkedDeque<>();
    /** Guvenli yere yeniden birakirken gelen olay. */
    private final ThreadLocal<Boolean> placing = ThreadLocal.withInitial(() -> false);

    DropListener(RoseAC plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        FightRules r = plugin.fightRules();
        deaths.removeIf(d -> System.nanoTime() - d.time > WINDOW);
        if (r.scatter < 0 || e.getKeepInventory() || e.getDrops().isEmpty()) {
            return;
        }
        Player p = e.getEntity();
        Location at = p.getLocation();
        Death d = new Death(at, e.getDrops());
        try {
            prepare(d, p, r);
            deaths.add(d);
        } catch (RuntimeException x) {
            // Esyalar oyunun kendi haliyle duser
            plugin.error(x);
        }
    }

    private void prepare(Death d, Player p, FightRules r) {
        Location at = d.at, from = at;
        World w = at.getWorld();
        if (solid(w, at.getX(), at.getY() + 0.25, at.getZ())) {
            // Duvarin, kumun icinde: oyun esyayi rastgele bir yana, duvarin disina itebilirdi
            Location safe = ground(p, at);
            from = safe != null && safe.distanceSquared(at) < 16 ? safe : beside(w, at);
        } else if (r.saveVoid && hollow(w, at)) {
            from = ground(p, at);
        }
        if (from == null) {
            from = at;
        }
        d.moved = from == at ? null : from.clone();
        double feet = from.getY();
        d.scatter = new Scatter(from.getX(), feet, from.getZ(), r.scatter, (x, z) -> top(w, x, z, feet), ThreadLocalRandom.current());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent e) {
        if (deaths.isEmpty() || placing.get()) {
            return;
        }
        Item item = e.getEntity();
        Location at = item.getLocation();
        for (Death d : deaths) {
            if (System.nanoTime() - d.time > WINDOW || d.at.getWorld() != at.getWorld() || d.at.distanceSquared(at) > 9 || !d.takes(item.getItemStack())) {
                continue;
            }
            if (d.left.isEmpty()) {
                deaths.remove(d);
            }
            if (d.moved == null || !place(e, d, item)) {
                push(d.scatter, item, at);
            }
            return;
        }
    }

    /** Esyayi guvenli yere birakir. @return olmadiysa false; esya oldugu yere duser */
    private boolean place(ItemSpawnEvent e, Death d, Item item) {
        placing.set(true);
        try {
            Item now = d.moved.getWorld().dropItem(d.moved, item.getItemStack());
            if (now.isDead()) {
                return false;
            }
            // Yenisi dunyada: asil birakilan hemen iptal edilir ki sonrasi ne olursa olsun esya cogalmasin
            e.setCancelled(true);
            now.setPickupDelay(item.getPickupDelay());
            push(d.scatter, now, d.moved);
            return true;
        } catch (RuntimeException x) {
            // Folia: orasi baska bir bolgenin
            return e.isCancelled();
        } finally {
            placing.set(false);
        }
    }

    private static void push(Scatter s, Item item, Location from) {
        double[] to = s.target();
        double dx = 0, dz = 0;
        if (to != null) {
            Block under = from.getWorld().getBlockAt((int) Math.floor(to[0]), (int) Math.floor(to[2] - 0.1), (int) Math.floor(to[1]));
            double far = Scatter.travel(from.getY() - to[2], slide(under.getType()));
            dx = (to[0] - from.getX()) / far;
            dz = (to[1] - from.getZ()) / far;
        }
        item.setVelocity(new Vector(dx, Scatter.UP, dz));
    }

    private static double slide(Material m) {
        String s = m.name();
        return s.equals("BLUE_ICE") ? 0.989 : s.endsWith("ICE") ? 0.98 : m == Material.SLIME_BLOCK ? 0.8 : 0.6;
    }

    // ------------------------------------------------------------------ zemin

    private static boolean solid(World w, double x, double y, double z) {
        return w.getBlockAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)).getType().isOccluding();
    }

    /** Esyayi yok eden ya da baska yere goturen blok. */
    private static boolean deadly(Material m) {
        String s = m.name();
        return m == Material.LAVA || m == Material.CACTUS || s.endsWith("FIRE") && !s.endsWith("CAMPFIRE") || s.endsWith("PORTAL") || s.equals("END_GATEWAY");
    }

    private static double top(World w, int x, int z, double feet) {
        int y = (int) Math.floor(feet + 0.05);
        for (int i = 0; i <= DEEP; i++, y--) {
            Block b = w.getBlockAt(x, y, z);
            Material m = b.getType();
            if (deadly(m)) {
                return Double.NaN;
            }
            if (m == Material.WATER) {
                return y;
            }
            if (!b.isPassable()) {
                double top = b.getBoundingBox().getMaxY();
                return top > feet + 0.05 ? Double.NaN : top;
            }
        }
        return Double.NaN;
    }

    private static int bottom(World w) {
        try {
            return (Integer) World.class.getMethod("getMinHeight").invoke(w);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** Altinda hic zemin yok: esyalar dunyanin disina duserdi. */
    private static boolean hollow(World w, Location at) {
        int x = at.getBlockX(), z = at.getBlockZ(), low = bottom(w);
        for (int y = Math.min(at.getBlockY(), w.getMaxHeight() - 1); y >= low; y--) {
            if (!w.getBlockAt(x, y, z).isPassable() || w.getBlockAt(x, y, z).getType() == Material.WATER) {
                return false;
            }
        }
        return true;
    }

    /** Oyuncunun son bastigi saglam yer; bilinmiyorsa ya da artik zemini yoksa null. */
    private Location ground(Player p, Location at) {
        PlayerData d = plugin.data(p);
        Location s = d == null ? null : d.safe;
        if (s == null || s.getWorld() != at.getWorld() || Math.hypot(s.getX() - at.getX(), s.getZ() - at.getZ()) > 64
                || solid(s.getWorld(), s.getX(), s.getY() + 0.25, s.getZ())) {
            return null;
        }
        // Kenarda dururken govdenin ortasi boslukta kalabilir: altinda zemin olan en yakin yere alinir
        double bestX = 0, bestZ = 0, best = 9;
        for (double dx = -0.6; dx <= 0.61; dx += 0.2) {
            for (double dz = -0.6; dz <= 0.61; dz += 0.2) {
                double far = dx * dx + dz * dz;
                if (far < best && !Double.isNaN(top(s.getWorld(), (int) Math.floor(s.getX() + dx), (int) Math.floor(s.getZ() + dz), s.getY()))) {
                    best = far;
                    bestX = dx;
                    bestZ = dz;
                }
            }
        }
        return best == 9 ? null : new Location(s.getWorld(), s.getX() + bestX, s.getY(), s.getZ() + bestZ);
    }

    /** Dolu blogun yanindaki ya da ustundeki en yakin bosluk; yoksa null. */
    private static Location beside(World w, Location at) {
        int x = at.getBlockX(), y = (int) Math.floor(at.getY() + 0.25), z = at.getBlockZ();
        int[][] all = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 2, 0}, {0, 3, 0}};
        for (int[] a : all) {
            Block b = w.getBlockAt(x + a[0], y + a[1], z + a[2]);
            if (b.isPassable() && !deadly(b.getType()) && !Double.isNaN(top(w, b.getX(), b.getZ(), b.getY()))) {
                return b.getLocation().add(0.5, 0, 0.5);
            }
        }
        return null;
    }
}
