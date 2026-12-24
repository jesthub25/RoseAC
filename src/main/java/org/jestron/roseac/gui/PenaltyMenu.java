package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Messages;
import org.jestron.roseac.config.Penalties;
import org.jestron.roseac.config.Penalties.Cause;
import org.jestron.roseac.config.Penalties.Step;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.violation.Staff;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** /ceza: once sebep, sonra basamak ve onay. Siradaki basamak onceki cezalara gore secili gelir. */
public final class PenaltyMenu extends Menu {

    private final String name;
    private final ItemStack skull;
    private final Map<String, Integer> before;
    /** Secilen sebep; ilk ekranda null. */
    private Cause cause;
    private int step;

    private PenaltyMenu(RoseAC plugin, String name, ItemStack skull, Map<String, Integer> before) {
        super(plugin, 54, plugin.messages().text("cezamenu.baslik", "oyuncu", name));
        this.name = name;
        this.skull = skull;
        this.before = before;
    }

    public static void show(RoseAC plugin, Player viewer, String wanted) {
        Player p = Bukkit.getPlayerExact(wanted);
        UUID id = p != null ? p.getUniqueId() : Compat.cachedId(wanted);
        String name = p != null ? p.getName() : wanted, uuid = id == null ? null : id.toString();
        long memory = plugin.penalties().memory;
        plugin.log().causes(name, uuid, memory <= 0 ? 0 : System.currentTimeMillis() - memory, n -> {
            int total = n.values().stream().mapToInt(x -> x).sum();
            ItemStack skull = MutesMenu.skull(uuid, plugin.messages().text("cezamenu.oyuncu", "oyuncu", name),
                    plugin.messages().lines("cezamenu.oyuncu-bilgi", "adet", total, "durum", plugin.messages().text(p != null ? "cezamenu.oyunda" : id != null || !Compat.knowsPlayers() ? "cezamenu.cevrimdisi" : "cezamenu.hic-girmemis")));
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline()) {
                    new PenaltyMenu(plugin, name, skull, n).open(viewer);
                }
            });
        });
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission("roseac.ceza");
    }

    private int count(Cause c) {
        return before.getOrDefault(c.reason.toLowerCase(Locale.ROOT), 0);
    }

    private String shown(Step s) {
        switch (s.kind) {
            case BAN:
                return text("cezamenu.ban", "sure", Punishments.format(s.ms));
            case MUTE:
                return text("cezamenu.mute", "sure", Punishments.format(s.ms));
            case KICK:
                return text("cezamenu.kick");
            default:
                return text("cezamenu.uyari");
        }
    }

    @Override
    void draw(Player viewer) {
        frame(6);
        set(4, skull, !viewer.hasPermission("roseac.izle") ? null : k -> RecordMenu.show(plugin, viewer, name, RecordMenu.Tab.SICIL));
        if (cause != null) {
            steps(viewer);
            return;
        }
        List<Cause> all = plugin.penalties().causes;
        for (int i = 0; i < all.size(); i++) {
            Cause c = all.get(i);
            int n = count(c), next = c.next(n);
            List<String> lore = new ArrayList<>(lines("cezamenu.sebep", "adet", n, "ceza", shown(c.steps.get(next))));
            for (int s = 0; s < c.steps.size(); s++) {
                lore.add(text(s == next ? "cezamenu.basamak-sirada" : "cezamenu.basamak", "sira", s + 1, "ceza", shown(c.steps.get(s))));
            }
            lore.add("");
            lore.add(text("cezamenu.sec"));
            set(10 + i / 7 * 9 + i % 7, item(material(c.icon, Material.PAPER), Messages.color(c.title), lore), k -> {
                cause = c;
                step = next;
                Compat.sound(viewer, "ui.button.click", 0.7f, 1f);
                redraw(viewer);
            });
        }
        if (all.isEmpty()) {
            set(22, item(Material.BARRIER, text("cezamenu.bos"), null), null);
        }
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
    }

    private void steps(Player viewer) {
        int n = count(cause);
        set(13, item(material(cause.icon, Material.PAPER), Messages.color(cause.title), lines("cezamenu.sebep", "adet", n, "ceza", shown(cause.steps.get(cause.next(n))))), null);
        int[] slots = centred(cause.steps.size(), 3);
        for (int i = 0; i < slots.length; i++) {
            Step s = cause.steps.get(i);
            int at = i;
            boolean can = viewer.hasPermission(s.permission());
            Material m = !can ? Material.GRAY_DYE : s.kind == Penalties.Kind.BAN ? Material.RED_DYE : s.kind == Penalties.Kind.MUTE ? Material.ORANGE_DYE : Material.YELLOW_DYE;
            ItemStack icon = item(m, text(at == step ? "cezamenu.secili" : "cezamenu.secenek", "sira", at + 1, "ceza", shown(s)),
                    lines(!can ? "cezamenu.izin-yok" : at == cause.next(n) ? "cezamenu.onerilen" : "cezamenu.baska"));
            set(slots[i], at == step ? glow(icon) : icon, k -> {
                if (can) {
                    step = at;
                    Compat.sound(viewer, "ui.button.click", 0.7f, 1.2f);
                } else {
                    Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
                }
                redraw(viewer);
            });
        }
        Step chosen = cause.steps.get(step);
        boolean can = viewer.hasPermission(chosen.permission());
        set(47, item(Material.ARROW, text("menu.geri"), null), k -> {
            cause = null;
            redraw(viewer);
        });
        set(49, item(can ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE, text("cezamenu.onayla"), lines("cezamenu.onayla-bilgi", "oyuncu", name, "ceza", shown(chosen), "sebep", cause.reason)), k -> {
            if (!can) {
                plugin.messages().send(viewer, "komut.izin-yok");
                return;
            }
            viewer.closeInventory();
            viewer.sendMessage(plugin.staff().apply(new Staff.Actor(viewer), name, chosen, cause.reason).text.split("\n"));
        });
        set(51, item(Material.RED_CONCRETE, text("menu.vazgec"), null), k -> viewer.closeInventory());
    }
}
