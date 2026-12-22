package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntPredicate;

/** Menulerin ortak tabani. Her yuva kendi tiklama isini tasir. */
abstract class Menu implements InventoryHolder {

    final RoseAC plugin;
    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    /** Acik menuler: eklenti kapanirken kapatilir, yoksa icindeki simgeler alinabilir. */
    private static final Set<UUID> OPEN = ConcurrentHashMap.newKeySet();
    private static final int[][] COLUMNS = {{}, {4}, {3, 5}, {2, 4, 6}, {1, 3, 5, 7}, {0, 2, 4, 6, 8}, {1, 2, 3, 5, 6, 7}, {1, 2, 3, 4, 5, 6, 7},
            {0, 1, 2, 3, 5, 6, 7, 8}, {0, 1, 2, 3, 4, 5, 6, 7, 8}};
    /** Gecis sirasinda yeni ekran once buraya cizilir. */
    private ItemStack[] buffer;
    private Sched.Task animation;

    Menu(RoseAC plugin, int size, String title) {
        this.plugin = plugin;
        this.inventory = Bukkit.createInventory(this, size, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    abstract void draw(Player viewer);

    void open(Player p) {
        redraw(p);
        p.openInventory(inventory);
        OPEN.add(p.getUniqueId());
    }

    /** Oyuncu menuyu kapatti ya da baska menuye gecti. */
    void closed(Player p) {
        stop();
        OPEN.remove(p.getUniqueId());
    }

    static Set<UUID> viewers() {
        return OPEN;
    }

    /** Bu menuye tiklayabilir mi. */
    boolean allowed(Player p) {
        return p.hasPermission("roseac.izle");
    }

    // ------------------------------------------------------------------ gecisler

    final void stop() {
        if (animation != null) {
            animation.cancel();
            animation = null;
        }
    }

    /** frame 0'dan baslayarak false donene kadar cagrilir. */
    final void play(Player p, long period, IntPredicate frame) {
        stop();
        int[] n = {0};
        Sched.Task[] self = {null};
        self[0] = Sched.repeat(plugin, p, () -> {
            boolean more;
            try {
                more = p.isOnline() && frame.test(n[0]++);
            } catch (RuntimeException e) {
                more = false;
                plugin.error(e);
            }
            if (!more) {
                self[0].cancel();
                if (animation == self[0]) {
                    animation = null;
                }
            }
        }, period);
        animation = self[0];
    }

    /**
     * Ekrani renkli bir dalga gecer, yeni icerik dalganin arkasindan belirir. Dalga bitene kadar tiklamalar islemez.
     *
     * @param forward soldan saga (ileri) ya da sagdan sola (geri)
     * @param next    yeni ekrani {@link #set} ile cizer
     * @param after   gecis bitince
     */
    final void sweep(Player p, Material pane, boolean forward, Runnable next, Runnable after) {
        stop();
        actions.clear();
        buffer = new ItemStack[inventory.getSize()];
        next.run();
        ItemStack[] target = buffer;
        buffer = null;
        Map<Integer, Consumer<ClickType>> ready = new HashMap<>(actions);
        actions.clear();
        ItemStack head = item(pane, " ", null), tail = item(Material.WHITE_STAINED_GLASS_PANE, " ", null);
        int rows = target.length / 9;
        Compat.sound(p, "item.book.page_turn", 0.7f, forward ? 1.1f : 0.9f);
        play(p, 1, f -> {
            for (int back = 0; back < 3; back++) {
                int c = f - back;
                if (c < 0 || c > 8) {
                    continue;
                }
                int column = forward ? c : 8 - c;
                for (int row = 0; row < rows; row++) {
                    int slot = row * 9 + column;
                    inventory.setItem(slot, back == 0 ? head : back == 1 ? tail : target[slot]);
                }
            }
            if (f < 10) {
                return true;
            }
            actions.putAll(ready);
            if (after != null) {
                // Ardindan baska bir gecis baslayabilir; bu dongu biterken onu durdurmamali
                Sched.player(plugin, p, after);
            }
            return false;
        });
    }

    /** n ogeyi verilen satira ortalar. */
    static int[] centred(int n, int row) {
        int[] c = COLUMNS[Math.max(0, Math.min(9, n))], out = new int[c.length];
        for (int i = 0; i < c.length; i++) {
            out[i] = row * 9 + c[i];
        }
        return out;
    }

    static Material pane(String color) {
        return material(color.toUpperCase(Locale.ROOT) + "_STAINED_GLASS_PANE", Material.GRAY_STAINED_GLASS_PANE);
    }

    /** Logo simgesi: gul fidani. */
    static Material rose() {
        return material("ROSE_BUSH", Material.POPPY);
    }

    /** Kenar cercevesi: kirmizi ve pembe camlar sirayla. */
    final void frame(int rows) {
        for (int i = 0; i < rows * 9; i++) {
            int x = i % 9, y = i / 9;
            if (y == 0 || y == rows - 1 || x == 0 || x == 8) {
                set(i, item(pane((x + y) % 2 == 0 ? "RED" : "PINK"), " ", null), null);
            }
        }
    }

    /** Listeli menulerin alt satiri; ortada degil, solda logo durur. */
    final void bottom() {
        for (int i = 45; i < 54; i++) {
            set(i, item(pane(i % 2 == 0 ? "PINK" : "RED"), " ", null), null);
        }
    }

    final void fill(Material pane, int from, int to) {
        for (int i = from; i < to; i++) {
            set(i, item(pane, " ", null), null);
        }
    }

    void redraw(Player p) {
        actions.clear();
        inventory.clear();
        draw(p);
    }

    void set(int slot, ItemStack item, Consumer<ClickType> action) {
        if (buffer != null) {
            buffer[slot] = item;
        } else {
            inventory.setItem(slot, item);
        }
        if (action != null) {
            actions.put(slot, action);
        } else {
            actions.remove(slot);
        }
    }

    void click(int slot, ClickType type) {
        Consumer<ClickType> a = actions.get(slot);
        if (a != null) {
            a.accept(type);
        }
    }

    String text(String key, Object... args) {
        return plugin.messages().text(key, args);
    }

    List<String> lines(String key, Object... args) {
        return plugin.messages().lines(key, args);
    }

    static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            i.setItemMeta(meta);
        }
        return i;
    }

    static ItemStack glow(ItemStack i) {
        ItemMeta meta = i.getItemMeta();
        if (meta != null && Compat.GLOW != null) {
            meta.addEnchant(Compat.GLOW, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            i.setItemMeta(meta);
        }
        return i;
    }

    static ItemStack head(OfflinePlayer p, String name, List<String> lore) {
        ItemStack i = item(Material.PLAYER_HEAD, name, lore);
        if (i.getItemMeta() instanceof SkullMeta) {
            SkullMeta s = (SkullMeta) i.getItemMeta();
            s.setOwningPlayer(p);
            i.setItemMeta(s);
        }
        return i;
    }

    static Material material(String name, Material fallback) {
        Material m = Material.getMaterial(name.toUpperCase(Locale.ROOT));
        return m == null || !m.isItem() || m == Material.AIR ? fallback : m;
    }
}
