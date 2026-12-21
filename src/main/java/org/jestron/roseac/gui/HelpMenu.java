package org.jestron.roseac.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.config.Guide;
import org.jestron.roseac.config.Guide.Step;
import org.jestron.roseac.config.Guide.Topic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** /roseac help: konular tek pencerede, renkli dalga gecisleriyle; adimlar ilerleme cubuguyla esit sirayla acilir. */
public final class HelpMenu extends Menu {

    private static final String CHECKS = "yardim-";
    private static final int BAR = 36;

    private Topic topic;

    private HelpMenu(RoseAC plugin) {
        super(plugin, 54, plugin.messages().text("yardim.baslik"));
    }

    /** @param id dogrudan acilacak konu; null ya da bilinmiyorsa konu listesi */
    public static void show(RoseAC plugin, Player p, String id) {
        HelpTour.stop(p);
        HelpMenu m = new HelpMenu(plugin);
        Topic t = id == null ? null : m.find(id);
        m.open(p);
        if (t != null) {
            m.go(p, t, true);
        } else {
            m.sweep(p, pane("PINK"), true, () -> m.home(p), null);
        }
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.izle") || p.hasPermission("roseac.bildirim");
    }

    /** Ilk kare: icerik dalgayla gelir. */
    @Override
    void draw(Player viewer) {
        fill(pane("BLACK"), 0, 54);
    }

    // ------------------------------------------------------------------ konu listesi

    private void home(Player p) {
        topic = null;
        fill(pane("BLACK"), 0, 9);
        fill(pane("BLACK"), 45, 54);
        set(4, glow(item(Material.KNOWLEDGE_BOOK, text("yardim.baslik"), lines("yardim.aciklama"))), null);
        List<Topic> all = plugin.guide().topics;
        int columns = all.size() <= 12 ? 4 : 7;
        for (int i = 0; i < all.size() && i < columns * 4; i++) {
            Topic t = all.get(i);
            int slot = 9 + i / columns * 9 + (columns == 4 ? 1 + i % 4 * 2 : 1 + i % 7);
            List<String> lore = new ArrayList<>(t.about);
            lore.addAll(lines("yardim.konu", "adim", t.steps.size()));
            set(slot, item(material(t.icon, Material.BOOK), t.title, lore), k -> go(p, t, true));
        }
        if (p.hasPermission("roseac.izle")) {
            set(45, item(Material.CHEST, text("yardim.menu"), null), k -> new MainMenu(plugin).open(p));
        }
        set(49, item(Material.BARRIER, text("yardim.kapat"), null), k -> p.closeInventory());
    }

    // ------------------------------------------------------------------ konu sayfasi

    private void go(Player p, Topic t, boolean forward) {
        sweep(p, pane(t.color), forward, () -> page(p, t), () -> reveal(p, t));
    }

    private void page(Player p, Topic t) {
        topic = t;
        fill(pane("BLACK"), 0, 9);
        fill(pane("BLACK"), 45, 54);
        fill(pane("GRAY"), BAR, BAR + 9);
        set(4, glow(item(material(t.icon, Material.BOOK), t.title, t.about)), null);
        List<Topic> all = plugin.guide().topics;
        int at = all.indexOf(t);
        set(45, item(Material.ARROW, text("yardim.geri"), null), k -> {
            Topic up = at < 0 ? find("korumalar") : null;
            if (up != null) {
                go(p, up, false);
            } else {
                sweep(p, pane("PINK"), false, () -> home(p), null);
            }
        });
        if (at > 0) {
            Topic before = all.get(at - 1);
            set(47, item(Material.SPECTRAL_ARROW, text("yardim.onceki", "konu", before.title), null), k -> go(p, before, false));
        }
        set(49, glow(item(Material.JUKEBOX, text("yardim.canli"), lines("yardim.canli-aciklama"))), k -> {
            p.closeInventory();
            HelpTour.start(plugin, p, t);
        });
        if (at >= 0 && at < all.size() - 1) {
            Topic after = all.get(at + 1);
            set(51, item(Material.SPECTRAL_ARROW, text("yardim.sonraki", "konu", after.title), null), k -> go(p, after, true));
        }
        set(53, item(Material.BARRIER, text("yardim.kapat"), null), k -> p.closeInventory());
    }

    private static int[] slots(int n) {
        if (n <= 7) {
            return centred(n, 2);
        }
        if (n <= 14) {
            int first = (n + 1) / 2;
            int[] a = centred(first, 1), b = centred(n - first, 3), out = new int[n];
            System.arraycopy(a, 0, out, 0, a.length);
            System.arraycopy(b, 0, out, a.length, b.length);
            return out;
        }
        int[] out = new int[Math.min(27, n)];
        for (int i = 0; i < out.length; i++) {
            out[i] = 9 + i;
        }
        return out;
    }

    /** Adimlar sirayla belirir; alttaki cubuk ve ses ayni anda ilerler. */
    private void reveal(Player p, Topic t) {
        if (topic != t) {
            return;
        }
        int[] slots = slots(t.steps.size());
        if (slots.length == 0) {
            return;
        }
        play(p, slots.length > 14 ? 1 : 3, f -> {
            Step s = t.steps.get(f);
            ItemStack i = icon(s);
            i.setAmount(Math.min(64, f + 1));
            set(slots[f], i, k -> click(p, t, f, k));
            bar(t, f, slots.length);
            Compat.sound(p, "block.note_block.hat", 0.5f, 0.8f + 1.0f * f / slots.length);
            return f + 1 < slots.length;
        });
    }

    private void bar(Topic t, int step, int count) {
        int full = (int) Math.ceil(9.0 * (step + 1) / count);
        for (int i = 0; i < 9; i++) {
            set(BAR + i, item(pane(i < full ? t.color : "GRAY"), text("yardim.ilerleme", "adim", step + 1, "toplam", count), null), null);
        }
    }

    private ItemStack icon(Step s) {
        List<String> lore = new ArrayList<>(s.text);
        if (!s.open.isEmpty()) {
            lore.addAll(lines("yardim.ac"));
        } else if (!s.command.isEmpty()) {
            lore.addAll(lines("yardim.komut", "komut", s.command.trim()));
        }
        return item(material(s.icon, Material.PAPER), s.title, lore);
    }

    private void click(Player p, Topic t, int index, ClickType k) {
        Step s = t.steps.get(index);
        if (!s.open.isEmpty()) {
            target(p, s.open);
        } else if (!s.command.isEmpty()) {
            p.closeInventory();
            Compat.sound(p, "entity.experience_orb.pickup", 0.5f, 1.4f);
            HelpTour.suggest(plugin, p, s);
        } else {
            bar(t, index, t.steps.size());
            Compat.sound(p, "block.note_block.pling", 0.5f, 0.8f + 1.0f * index / t.steps.size());
        }
    }

    private void target(Player p, String to) {
        Topic t = find(to);
        if (t != null) {
            go(p, t, true);
            return;
        }
        if (!p.hasPermission("roseac.izle")) {
            plugin.messages().send(p, "komut.izin-yok");
            return;
        }
        switch (to.toLowerCase(Locale.ROOT)) {
            case "duzey":
                LevelMenu.show(plugin, p);
                return;
            case "oyuncular":
                new PlayersMenu(plugin, 0).open(p);
                return;
            default:
                Category c = category(to);
                (c == null ? new MainMenu(plugin) : new CategoryMenu(plugin, c)).open(p);
        }
    }

    private static Category category(String s) {
        for (Category c : Category.values()) {
            if (c.name().equalsIgnoreCase(s)) {
                return c;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ koruma listesi (koddan uretilir, hep guncel)

    private Topic find(String id) {
        if (id.toLowerCase(Locale.ROOT).startsWith(CHECKS)) {
            Category c = category(id.substring(CHECKS.length()));
            return c == null ? null : checks(c);
        }
        return plugin.guide().topic(id);
    }

    private Topic checks(Category c) {
        List<Step> steps = new ArrayList<>();
        for (CheckType t : CheckType.ALL) {
            if (t.category != c) {
                continue;
            }
            List<String> text = new ArrayList<>(lines("yardim.koruma", "aciklama", t.description));
            for (Checks l : plugin.levels().values()) {
                CheckConfig k = l.get(t);
                String what = !k.enabled ? text("yardim.koruma-kapali") : k.punishment.equals("yok") ? text("yardim.koruma-bildirir")
                        : text("yardim.koruma-ceza", "ceza", k.punishment, "vl", Checks.number(k.punishAt));
                text.add(text("yardim.koruma-satir", "duzey", LevelMenu.title(plugin, l.level), "ne", what));
            }
            steps.add(new Step(text("yardim.koruma-ad", "ad", t.display()), c.icon, text, "", c.name()));
        }
        String[] colors = {"LIGHT_BLUE", "RED", "ORANGE", "YELLOW", "LIME", "MAGENTA"};
        return new Topic(CHECKS + c.name(), text("yardim.koruma-baslik", "kategori", c.title), c.icon, colors[c.ordinal() % colors.length],
                Collections.singletonList(text("yardim.koruma-ozet", "adet", steps.size())), steps);
    }
}
