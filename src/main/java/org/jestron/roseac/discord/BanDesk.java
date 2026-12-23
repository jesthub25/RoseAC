package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Staff;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Discord'da /yasak ve /vanish. Yetki {@link Desk} icinde denetlenir. */
final class BanDesk {

    private static final int PAGE = 12;

    private final RoseAC plugin;
    private final Desk desk;

    BanDesk(RoseAC plugin, Desk desk) {
        this.plugin = plugin;
        this.desk = desk;
    }

    static JsonArray banCommands(JsonObject player) {
        JsonObject time = Desk.option(3, "sure", "Örnek: 7d, 12h, 30m. 0 = süresiz (boş = yasak.yml'deki)", false, false), why = Desk.option(3, "sebep", "Oyuncuya gösterilen sebep", false, false);
        return Json.array(
                Desk.sub("ver", "Oyuncuyu yasakla", player, time, why),
                Desk.sub("kaldir", "Yasağı kaldır", Desk.option(3, "oyuncu", "Yasaklı oyuncu, IP adresi ya da #numara", true, true), Desk.option(3, "sebep", "Neden affedildi", false, false)),
                Desk.sub("liste", "Yasaklı oyuncular", Desk.option(4, "sayfa", "Sayfa numarası", false, false)),
                Desk.sub("bilgi", "Oyuncunun yasağı ve eski yasakları", player),
                Desk.sub("ip", "Oyundaki oyuncunun IP adresini yasakla", player, time, why));
    }

    static JsonArray vanishCommands(JsonObject player) {
        return Json.array(
                Desk.sub("liste", "Vanish'teki yetkililer"),
                Desk.sub("ac", "Oyundaki yetkiliyi gizle", player),
                Desk.sub("kapat", "Oyundaki yetkiliyi göster", player));
    }

    /** @return anlasilmazsa -1 */
    private long time(JsonObject options) {
        String t = Json.text(options, "sure").trim();
        return t.isEmpty() ? plugin.banRules().fallback : Punishments.length(t);
    }

    void ban(Answer a, Desk.Who who, String what, String player, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Staff staff = plugin.staff();
        Staff.Actor by = new Staff.Actor(who.name, who.top);
        String why = Json.text(options, "sebep");
        switch (what) {
            case "ver":
            case "ip": {
                long ms = time(options);
                if (ms < 0) {
                    a.text("Süre anlaşılamadı", "Örnek: `7d`, `12h`, `30m` ya da süresiz için `0`", Look.GRAY);
                } else if (plugin.banRules().needReason && why.trim().isEmpty()) {
                    a.text("Sebep yazmalısın", "", Look.GRAY);
                } else {
                    desk.result(a, who, desk.game(() -> what.equals("ip") ? staff.banAddress(by, player, ms, why) : staff.ban(by, player, ms, why)));
                }
                return;
            }
            case "kaldir":
                desk.result(a, who, desk.game(() -> staff.unban(by, player, why)));
                return;
            case "bilgi":
                info(a, player);
                return;
            default:
                list(a, Desk.page(Json.text(options, "sayfa")));
        }
    }

    private void info(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Ban now = plugin.bans().of(player);
        CompletableFuture<List<Ban>> f = new CompletableFuture<>();
        plugin.bans().history(player, f::complete);
        List<Ban> all = f.get(12, TimeUnit.SECONDS);
        if (all == null) {
            a.text("Yasaklar okunamadı", "Veritabanına ulaşılamıyor.", Look.GRAY);
            return;
        }
        JsonObject record = Look.button(Look.GRAY_BUTTON, "Sicil", "\uD83D\uDCDC", "sicil|" + player);
        a.message(Look.message(BanCards.history(plugin.settings(), now == null ? player : now.name, now, all), now == null
                ? Look.row(record, Look.button(Look.RED_BUTTON, "Yasakla", "\uD83D\uDD28", "ban|" + player)) : Look.row(record, Look.button(Look.GREEN_BUTTON, "Affet", "\uD83D\uDD4A\uFE0F", "af|" + now.name))));
    }

    void list(Answer a, int page) throws IOException {
        List<Ban> all = plugin.bans().list();
        if (all.isEmpty()) {
            a.text("Yasaklı oyuncu yok", plugin.staff().foreign() ? "Yasaklar cezalar.yml'deki ban eklentisinde tutuluyor." : "", Look.GREEN);
            return;
        }
        int pages = (all.size() + PAGE - 1) / PAGE, now = Math.min(page, pages);
        List<String> lines = new ArrayList<>();
        for (Ban b : all.subList((now - 1) * PAGE, Math.min(all.size(), now * PAGE))) {
            lines.add("`#" + b.number() + "` **" + BanCards.who(b) + "** " + (b.until == 0 ? "süresiz" : "bitiş <t:" + b.until / 1000 + ":R>") + ": " + Look.plain(Look.cut(b.reason, 80))
                    + " (" + Look.plain(b.by) + ", <t:" + b.time / 1000 + ":d>)");
        }
        JsonObject e = Look.embed("Yasaklılar: " + all.size(), String.join("\n", lines), Look.RED);
        Look.footer(e, "Sayfa " + now + "/" + pages);
        JsonArray turn = new JsonArray();
        if (now > 1) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Önceki", "\u25C0\uFE0F", "banlar|-|" + (now - 1)));
        }
        if (now < pages) {
            turn.add(Look.button(Look.GRAY_BUTTON, "Sonraki", "\u25B6\uFE0F", "banlar|-|" + (now + 1)));
        }
        a.message(turn.size() == 0 ? Look.message(e) : Look.message(e, Json.object("type", 1, "components", turn)));
    }

    void vanish(Answer a, Desk.Who who, String what, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        if (what.equals("ac") || what.equals("kapat")) {
            Staff.Actor by = new Staff.Actor(who.name, who.top);
            desk.result(a, who, desk.game(() -> plugin.staff().vanish(by, player, what.equals("ac"))));
            return;
        }
        List<String> names = desk.game(() -> plugin.vanish().names());
        a.text(names.isEmpty() ? "Vanish'te kimse yok" : "Vanish'te: " + names.size(), Look.plain(String.join("\n", names)), names.isEmpty() ? Look.GRAY : Look.GREEN);
    }
}
