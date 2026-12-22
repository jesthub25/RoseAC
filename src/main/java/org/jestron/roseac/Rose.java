package org.jestron.roseac;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.config.Messages;
import org.jestron.roseac.gui.LevelMenu;

import java.util.List;
import java.util.Locale;

/** Piksel gul logosu: sohbette renkli bloklar, konsolda harfler. */
public final class Rose {

    private static final String[] PIXELS = {
            "..CCCCC..",
            ".CPPLPPC.",
            "CPDDDDDPC",
            "CPDLWDPPC",
            "CPDDLDPPC",
            "CCPDDPPCC",
            ".DCCPCCD.",
            "gGgDDDgGg",
            ".gGgGgGg."};
    /** Tam blok 9 piksel; ayni genislikte bosluk: ince (4) + kalin (5). */
    private static final String BLANK = "\u00a7r \u00a7l \u00a7r";

    private Rose() {
    }

    private static String chat(char c) {
        switch (c) {
            case 'D':
                return "&#6e0826";
            case 'C':
                return "&#c4123a";
            case 'P':
                return "&#ff2e63";
            case 'L':
                return "&#ff85a1";
            case 'W':
                return "&#ffc4d0";
            case 'G':
                return "&#4caf50";
            default:
                return "&#216930";
        }
    }

    /** /roseac hakkinda */
    public static void about(RoseAC plugin, CommandSender to) {
        List<String> text = plugin.messages().lines("komut.hakkinda", "surum", plugin.getDescription().getVersion(), "kontrol", plugin.activeChecks(),
                "duzey", LevelMenu.title(plugin, plugin.checks().level), "sunucu", ClientName.of(ServerVersion.protocol()),
                "tps", String.format(Locale.ROOT, "%.1f", plugin.health().tps()), "discord", plugin.discord().summary());
        if (!(to instanceof Player)) {
            for (String s : text) {
                if (!ChatColor.stripColor(s).trim().isEmpty()) {
                    to.sendMessage(s);
                }
            }
            return;
        }
        for (int y = 0; y < PIXELS.length; y++) {
            StringBuilder b = new StringBuilder();
            char last = 0;
            for (char c : PIXELS[y].toCharArray()) {
                if (c == '.') {
                    b.append(BLANK);
                } else {
                    b.append(c == last ? "" : Messages.color(chat(c))).append('\u2588');
                }
                last = c;
            }
            to.sendMessage(b + "\u00a7r  " + (y < text.size() ? text.get(y) : ""));
        }
    }

    /** Acilista konsola; yalniz temel renkler, her pencerede duzgun gorunur. */
    static void banner(String version, String state) {
        String[] side = {"", "", "\u00a7c\u00a7lR o s e A C  \u00a7f" + version, "\u00a77Jestron", "", "\u00a77" + state, "", "", ""};
        for (int y = 0; y < PIXELS.length; y++) {
            StringBuilder b = new StringBuilder("  ");
            for (char c : PIXELS[y].toCharArray()) {
                b.append(c == '.' ? "  " : c == 'D' ? "\u00a74##" : c == 'C' ? "\u00a7c##" : c == 'P' ? "\u00a7coo" : c == 'L' ? "\u00a7d++" : c == 'W' ? "\u00a7f::" : c == 'G' ? "\u00a7a%%" : "\u00a72%%");
            }
            Bukkit.getConsoleSender().sendMessage(b + "   " + side[y]);
        }
    }
}
