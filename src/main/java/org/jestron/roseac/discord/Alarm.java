package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Settings;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** TPS uzun sure duserse haber verir; duzelince ayni ileti guncellenir. */
final class Alarm {

    private static final int NEED = 25;
    private static final long QUIET = 900_000L;

    private final RoseAC plugin;
    private final Bot bot;
    private int low;
    private int fine;
    private long since;
    private long last;
    private double worst;
    private String message = "";
    private String channel = "";

    Alarm(RoseAC plugin, Bot bot) {
        this.plugin = plugin;
        this.bot = bot;
    }

    /** Saniyede bir, botun is parcaciginda. */
    void tick(Settings s) throws IOException {
        if (s.lowTps <= 0) {
            return;
        }
        double tps = plugin.health().tps();
        long now = System.currentTimeMillis();
        if (tps < s.lowTps) {
            low++;
            fine = 0;
            worst = since == 0 ? tps : Math.min(worst, tps);
            if (since == 0) {
                since = now;
            }
            if (low == NEED && now - last > QUIET) {
                last = now;
                channel = s.botAlertChannel;
                message = bot.post(channel, Look.message(embed("\u26A0\uFE0F TPS düştü: " + String.format(Locale.ROOT, "%.1f", tps), worlds(), Look.AMBER)), null);
            }
            return;
        }
        if (since == 0 || ++fine < NEED) {
            return;
        }
        if (!message.isEmpty()) {
            long minutes = Math.max(1, (now - since) / 60_000L);
            bot.rest.call("PATCH", "/channels/" + channel + "/messages/" + message, Look.message(embed("\u2705 TPS düzeldi",
                    minutes + " dakika sürdü, en düşük TPS: " + String.format(Locale.ROOT, "%.1f", worst), Look.GREEN)));
        }
        message = "";
        low = 0;
        fine = 0;
        since = 0;
    }

    private JsonObject embed(String title, String text, int color) {
        JsonObject e = Look.card("tps", title, text, color);
        Look.field(e, "Oyuncu", String.valueOf(plugin.all().size()));
        Look.field(e, "Bellek", memory());
        Look.field(e, "RoseAC yükü", String.format(Locale.ROOT, "%.2f ms/tik", plugin.health().load()));
        Look.time(e, System.currentTimeMillis());
        return e;
    }

    static String memory() {
        Runtime r = Runtime.getRuntime();
        return (r.totalMemory() - r.freeMemory() >> 20) + "/" + (r.maxMemory() >> 20) + " MB";
    }

    /** Dunyalarin yuku, en kalabalik basta. Folia'da baska bolgenin varliklari sayilamaz. */
    static List<String> count() {
        List<String> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            out.add("**" + Look.plain(w.getName()) + "** " + w.getPlayers().size() + " oyuncu"
                    + (Sched.FOLIA ? "" : ", " + w.getEntities().size() + " varlık, " + w.getLoadedChunks().length + " chunk"));
        }
        return out;
    }

    private String worlds() {
        CompletableFuture<List<String>> f = new CompletableFuture<>();
        Sched.later(plugin, () -> {
            try {
                f.complete(count());
            } catch (RuntimeException e) {
                f.complete(new ArrayList<>());
            }
        }, 1);
        try {
            return String.join("\n", f.get(15, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            return "Sunucu şu an cevap vermiyor.";
        }
    }
}
