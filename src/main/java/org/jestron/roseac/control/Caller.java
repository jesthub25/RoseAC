package org.jestron.roseac.control;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.violation.Staff;

import java.util.function.BiConsumer;

/** Kontrol islemini isteyen: oyundaki yetkili, konsol ya da Discord'daki yetkili. */
public final class Caller {

    public final String name;
    /** Oyundan ya da konsoldan; Discord'dan isteyen oyunda da degilse null. */
    private final CommandSender sender;
    /** Discord kullanicisi; oyundan istendiyse null. */
    final String discord;
    /** Discord'a cevap: iletinin anahtari ve renksiz metni; ilk ileti yeter. */
    private final BiConsumer<String, String> answer;

    /** Yetki sinirinda sayilan. */
    final Staff.Actor actor;

    private Caller(String name, CommandSender sender, String discord, BiConsumer<String, String> answer, Staff.Actor actor) {
        this.actor = actor;
        this.name = name;
        this.sender = sender;
        this.discord = discord;
        this.answer = answer;
    }

    public static Caller of(CommandSender s) {
        return new Caller(s.getName(), s, null, null, new Staff.Actor(s));
    }

    /** @param ingame eslesmis hesabiyla su an oyundaysa oyuncusu; degilse null */
    public static Caller discord(String name, String id, Player ingame, Staff.Actor actor, BiConsumer<String, String> answer) {
        return new Caller(ingame == null ? name : ingame.getName(), ingame, id, answer, actor);
    }

    /** Oyundaysa oyuncusu; degilse null. */
    Player player() {
        return sender instanceof Player && ((Player) sender).isOnline() ? (Player) sender : null;
    }

    /** Hazir metin, nereden istediyse oraya. */
    void refuse(String text) {
        if (sender != null) {
            sender.sendMessage(text);
        }
        if (answer != null) {
            answer.accept("sinir", ChatColor.stripColor(text));
        }
    }

    /** Nereden istediyse oraya. */
    void say(RoseAC plugin, String key, Object... args) {
        tell(plugin, key, args);
        reply(plugin, key, args);
    }

    /** Yalniz oyundakine. */
    void tell(RoseAC plugin, String key, Object... args) {
        if (sender != null) {
            plugin.messages().send(sender, key, args);
        }
    }

    /** Yalniz Discord'dakine. */
    void reply(RoseAC plugin, String key, Object... args) {
        if (answer != null) {
            answer.accept(key, ChatColor.stripColor(plugin.messages().bare(key, args)));
        }
    }
}
