package org.jestron.roseac.gui;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Guide.Step;
import org.jestron.roseac.config.Guide.Topic;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Canli anlatim: konu ekranda yazi yazilir gibi akar; ses, metin ve ilerleme cubugu ayni anda ilerler. Egilince durur. */
final class HelpTour {

    private static final Map<UUID, Sched.Task> RUNNING = new ConcurrentHashMap<>();
    /** Satir bittikten sonra okuma payi: sabit sure + harf basina. */
    private static final int HOLD = 26;

    private final RoseAC plugin;
    private final Player p;
    private final Topic topic;
    private final List<String[]> lines = new ArrayList<>();
    private final List<Integer> stepOf = new ArrayList<>();
    private int line;
    private int shown;
    private int hold;
    private int age;
    private Sched.Task task;

    private HelpTour(RoseAC plugin, Player p, Topic topic) {
        this.plugin = plugin;
        this.p = p;
        this.topic = topic;
        for (int i = 0; i < topic.steps.size(); i++) {
            Step s = topic.steps.get(i);
            for (String t : s.text) {
                if (!ChatColor.stripColor(t).trim().isEmpty()) {
                    lines.add(new String[]{s.title, t});
                    stepOf.add(i);
                }
            }
        }
    }

    static void start(RoseAC plugin, Player p, Topic topic) {
        stop(p);
        HelpTour t = new HelpTour(plugin, p, topic);
        if (t.lines.isEmpty()) {
            return;
        }
        t.task = Sched.repeat(plugin, p, t::tick, 1);
        RUNNING.put(p.getUniqueId(), t.task);
    }

    static void stop(Player p) {
        Sched.Task t = RUNNING.remove(p.getUniqueId());
        if (t != null) {
            t.cancel();
        }
    }

    /** Renk kodlarini bozmadan ilk n harf. */
    static String visible(String s, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && n > 0; i++) {
            char c = s.charAt(i);
            b.append(c);
            if (c == ChatColor.COLOR_CHAR && i + 1 < s.length()) {
                b.append(s.charAt(++i));
            } else {
                n--;
            }
        }
        return b.toString();
    }

    private void tick() {
        age++;
        if (!p.isOnline() || age > 10 && p.isSneaking()) {
            stop(p);
            if (p.isOnline()) {
                p.sendTitle(" ", plugin.messages().text("yardim.canli-durdu"), 0, 20, 10);
            }
            return;
        }
        if (hold > 0) {
            if (--hold > 0) {
                return;
            }
            shown = 0;
            if (++line >= lines.size()) {
                stop(p);
                finish();
                return;
            }
        }
        String[] l = lines.get(line);
        int length = ChatColor.stripColor(l[1]).length(), step = stepOf.get(line);
        shown = Math.min(length, shown + 2);
        p.sendTitle(l[0], visible(l[1], shown), 0, 60, 10);
        if (shown % 6 < 2) {
            Compat.sound(p, "block.note_block.hat", 0.25f, 1.6f);
        }
        if (shown == 2) {
            progress(step);
            if (line == 0 || stepOf.get(line - 1) != step) {
                Compat.sound(p, "block.note_block.pling", 0.5f, 0.8f + 1.0f * step / topic.steps.size());
            }
        }
        if (shown >= length) {
            hold = HOLD + length / 2;
        }
    }

    private void progress(int step) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < topic.steps.size(); i++) {
            b.append(i <= step ? "\u00a7d\u25ae" : "\u00a78\u25ae");
        }
        String text = plugin.messages().text("yardim.canli-cubuk", "cubuk", b, "adim", step + 1, "toplam", topic.steps.size());
        p.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(TextComponent.fromLegacyText(text)));
    }

    private void finish() {
        p.sendTitle(topic.title, plugin.messages().text("yardim.canli-bitti"), 5, 40, 15);
        Compat.sound(p, "entity.player.levelup", 0.5f, 1.4f);
        send(plugin.messages().text("yardim.canli-son", "konu", topic.title), ClickEvent.Action.RUN_COMMAND, "/roseac help " + topic.id);
    }

    private void send(String text, ClickEvent.Action action, String value) {
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(text));
        c.setClickEvent(new ClickEvent(action, value));
        p.spigot().sendMessage(c);
    }

    /** Adimin metnini ve tiklaninca sohbet kutusuna gelen komutunu yazar. */
    static void suggest(RoseAC plugin, Player p, Step s) {
        p.sendMessage(s.title);
        for (String l : s.text) {
            p.sendMessage(" " + l);
        }
        TextComponent c = new TextComponent(TextComponent.fromLegacyText(plugin.messages().text("yardim.yaz", "komut", s.command.trim())));
        c.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, s.command));
        p.spigot().sendMessage(c);
    }
}
