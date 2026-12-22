package org.jestron.roseac.control;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;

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

    private Caller(String name, CommandSender sender, String discord, BiConsumer<String, String> answer) {
        this.name = name;
        this.sender = sender;
        this.discord = discord;
        this.answer = answer;
    }

    public static Caller of(CommandSender s) {
        return new Caller(s.getName(), s, null, null);
    }

    /** @param ingame eslesmis hesabiyla su an oyundaysa oyuncusu; degilse null */
    public static Caller discord(String name, String id, Player ingame, BiConsumer<String, String> answer) {
        return new Caller(ingame == null ? name : ingame.getName(), ingame, id, answer);
    }

    /** Oyundaysa oyuncusu; degilse null. */
    Player player() {
        return sender instanceof Player && ((Player) sender).isOnline() ? (Player) sender : null;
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
