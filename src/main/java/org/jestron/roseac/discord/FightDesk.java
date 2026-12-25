package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.fight.Fights;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Discord'da /savas ve savastan kacma karti. */
final class FightDesk {

    private final RoseAC plugin;
    private final Desk desk;

    FightDesk(RoseAC plugin, Desk desk) {
        this.plugin = plugin;
        this.desk = desk;
    }

    static JsonArray commands(JsonObject player) {
        return Json.array(
                Desk.sub("liste", "Şu an savaşta olanlar"),
                Desk.sub("bak", "Oyuncu kaç kez savaştan kaçmış, şu an savaşta mı", player),
                Desk.sub("bitir", "Oyuncuyu savaştan çıkar", player));
    }

    static JsonObject card(Settings s, String name, String uuid, String foe, String where, int count, long memory, boolean killed) {
        JsonObject e = Look.card("savas", "\u2694\uFE0F " + Look.plain(name) + " savaştan kaçtı",
                killed ? "Oyundan çıkınca öldü, eşyaları yere düştü." : "Savaşırken oyundan çıktı.", Look.AMBER);
        Look.head(e, s, name, uuid);
        Look.field(e, "Rakip", Look.plain(foe));
        Look.field(e, "Son " + Punishments.format(memory), count + ". kaçış");
        Look.field(e, "Konum", Look.plain(where));
        Look.time(e, System.currentTimeMillis());
        return e;
    }

    void act(Answer a, Desk.Who who, String what, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (!plugin.fightRules().active) {
            a.text("Savaş sistemi kapalı", "Açmak için savas.yml içinde `aktif: true` yap.", Look.GRAY);
        } else if (what.equals("bitir")) {
            desk.result(a, who, desk.game(() -> plugin.staff().peace(desk.actor(who), player)));
        } else if (what.equals("bak")) {
            look(a, player);
        } else {
            list(a);
        }
    }

    private void list(Answer a) throws IOException {
        List<Fights.View> all = plugin.fights().list();
        StringBuilder b = new StringBuilder();
        for (Fights.View v : all.subList(0, Math.min(25, all.size()))) {
            b.append("**").append(Look.plain(v.name)).append("** ").append(v.left).append(" sn, rakip: ").append(Look.plain(Look.cut(v.rivals, 80))).append('\n');
        }
        a.message(Look.message(Look.embed("Savaşta: " + all.size(), all.isEmpty() ? "Şu an kimse savaşmıyor." : b.toString(), all.isEmpty() ? Look.GREEN : Look.AMBER)));
    }

    private void look(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        String[] shown = {player};
        UUID id = desk.game(() -> {
            Player p = Bukkit.getPlayerExact(player);
            UUID x = p != null ? p.getUniqueId() : Compat.cachedId(player);
            OfflinePlayer known = x == null ? null : Bukkit.getOfflinePlayer(x);
            shown[0] = known == null || known.getName() == null ? player : known.getName();
            return x;
        });
        if (id == null) {
            a.text("Oyuncu bulunamadı", Look.plain(player) + " bu sunucuda oynamamış ya da adı yanlış.", Look.GRAY);
            return;
        }
        long memory = plugin.fightRules().memory;
        CompletableFuture<Integer> f = new CompletableFuture<>();
        plugin.log().flights(id.toString(), System.currentTimeMillis() - memory, f::complete);
        int n = f.get(12, TimeUnit.SECONDS);
        Fights.View v = plugin.fights().of(id);
        JsonObject e = Look.embed(Look.plain(shown[0]), v == null ? "Şu an savaşta değil." : "Savaşta: " + v.left + " sn, rakip: " + Look.plain(v.rivals), v == null ? Look.GREEN : Look.AMBER);
        Look.head(e, plugin.settings(), shown[0], id.toString());
        Look.field(e, "Savaştan kaçma (son " + Punishments.format(memory) + ")", n + " kez");
        a.message(Look.message(e));
    }
}
