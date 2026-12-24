package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.config.VpnRules;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.violation.Staff;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Discord'da /vpn ve VPN bildirimleri. IP adresi hic yazilmaz. */
final class VpnDesk {

    private final RoseAC plugin;
    private final Desk desk;

    VpnDesk(RoseAC plugin, Desk desk) {
        this.plugin = plugin;
        this.desk = desk;
    }

    static JsonArray commands(JsonObject player) {
        return Json.array(
                Desk.sub("durum", "Mod, bu açılışın sayıları ve son yakalananlar"),
                Desk.sub("bak", "Oyundaki oyuncunun bağlantısının türü, sağlayıcısı, ülkesi", player),
                Desk.sub("izin", "Oyuncu VPN ile girebilsin", player),
                Desk.sub("izinkaldir", "VPN iznini geri al", player),
                Desk.sub("mod", "VPN ile gireni engelle, yalnızca uyar ya da kapat", Desk.pick("mod", "Yeni mod", true, "Engelle", "engelle", "Uyar", "uyar", "Kapalı", "kapali")));
    }

    static String flag(String country) {
        if (!country.matches("[A-Za-z]{2}")) {
            return "?";
        }
        String c = country.toUpperCase(Locale.ENGLISH);
        return new String(Character.toChars(0x1F1E6 + c.charAt(0) - 'A')) + new String(Character.toChars(0x1F1E6 + c.charAt(1) - 'A')) + " " + c;
    }

    private String kind(Vpn.Kind k) {
        return ChatColor.stripColor(plugin.vpn().kind(k));
    }

    JsonObject card(Settings s, Vpn.Catch c) {
        String kind = kind(c.kind);
        JsonObject e = Look.card("vpn", (c.stopped ? "\u26D4 " : "\uD83D\uDEF0\uFE0F ") + Look.plain(c.name) + (c.stopped ? " giremedi: " : " girdi: ") + kind,
                c.stopped ? "Güvendiğin bir oyuncuysa izin ver, yeniden girebilir." : "Engellenmedi, yalnızca haber veriliyor.", c.stopped ? Look.RED : Look.AMBER);
        Look.head(e, s, c.name, c.uuid);
        Look.field(e, "Tür", kind);
        Look.field(e, "Sağlayıcı", Look.plain(c.provider.isEmpty() ? "?" : c.provider));
        Look.field(e, "Ülke", flag(c.country));
        Look.time(e, c.time);
        return e;
    }

    static JsonObject buttons(Vpn.Catch c) {
        return Look.row(Look.button(Look.GREEN_BUTTON, "VPN izni ver", "\u2705", "vpn|" + c.name + "|izin"), Look.button(Look.GRAY_BUTTON, "Dosya", "\uD83D\uDDC2\uFE0F", "dosya|" + c.name),
                Look.button(Look.RED_BUTTON, "Yasakla", "\uD83D\uDD28", "ban|" + c.name));
    }

    void act(Answer a, Desk.Who who, String what, String player, JsonObject options) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Staff.Actor by = new Staff.Actor(who.name, who.top);
        switch (what) {
            case "izin":
            case "izinkaldir":
                desk.result(a, who, desk.game(() -> plugin.staff().vpn(by, player, what.equals("izin"))));
                return;
            case "mod": {
                String m = Json.text(options, "mod");
                VpnRules.Mode mode = m.equals("engelle") ? VpnRules.Mode.ENGELLE : m.equals("uyar") ? VpnRules.Mode.UYAR : VpnRules.Mode.KAPALI;
                desk.result(a, who, desk.game(() -> plugin.staff().vpnMode(by, mode)));
                return;
            }
            case "bak":
                look(a, player);
                return;
            default:
                a.message(Look.message(status()));
        }
    }

    private void look(Answer a, String player) throws IOException, InterruptedException, ExecutionException, TimeoutException {
        Player p = desk.game(() -> Bukkit.getPlayerExact(player));
        if (p == null) {
            Vpn.Catch c = plugin.vpn().of(player);
            if (c == null) {
                a.text(Look.plain(player) + " çevrimiçi değil", "VPN ile yakalandığına dair kayıt da yok.", Look.GRAY);
            } else {
                a.message(Look.message(card(plugin.settings(), c), buttons(c)));
            }
            return;
        }
        InetSocketAddress at = p.getAddress();
        CompletableFuture<Vpn.Verdict> f = new CompletableFuture<>();
        if (at == null || at.getAddress() == null) {
            f.complete(null);
        } else {
            plugin.vpn().look(at.getAddress().getHostAddress(), f::complete);
        }
        Vpn.Verdict v = f.get(12, TimeUnit.SECONDS);
        if (v == null) {
            a.text("Öğrenilemedi", plugin.vpn().problem().isEmpty() ? "Servis cevap vermedi." : Look.plain(plugin.vpn().problem()), Look.GRAY);
            return;
        }
        JsonObject e = Look.embed(Look.plain(p.getName()) + ": " + kind(v.kind), plugin.vpn().allowed(p.getName()) ? "\u2705 VPN izni var." : "", v.kind == Vpn.Kind.TEMIZ ? Look.GREEN : Look.AMBER);
        Look.head(e, plugin.settings(), p.getName(), p.getUniqueId().toString());
        Look.field(e, "Sağlayıcı", Look.plain(v.provider.isEmpty() ? "?" : v.provider));
        Look.field(e, "Ülke", flag(v.country));
        if (v.risk >= 0) {
            Look.field(e, "Risk", v.risk + "/100");
        }
        a.message(Look.message(e));
    }

    private JsonObject status() {
        Vpn v = plugin.vpn();
        VpnRules r = plugin.vpnRules();
        StringBuilder b = new StringBuilder();
        List<Vpn.Catch> all = v.catches();
        for (Vpn.Catch c : all.subList(0, Math.min(10, all.size()))) {
            b.append(c.stopped ? "\u26D4" : "\uD83D\uDEF0\uFE0F").append(" **").append(Look.plain(c.name)).append("** ").append(kind(c.kind)).append(", ")
                    .append(Look.plain(Look.cut(c.provider.isEmpty() ? "?" : c.provider, 40))).append(" ").append(flag(c.country)).append(" <t:").append(c.time / 1000).append(":R>\n");
        }
        JsonObject e = Look.embed("VPN engeli: " + ChatColor.stripColor(plugin.messages().text("vpn.modlar." + r.mode.name().toLowerCase(Locale.ENGLISH))),
                b.length() == 0 ? "Henüz kimse yakalanmadı." : b.toString(), r.mode == VpnRules.Mode.KAPALI ? Look.GRAY : v.problem().isEmpty() ? Look.GREEN : Look.AMBER);
        Look.field(e, "Bu açılışta engellenen", String.valueOf(v.stopped.get()));
        Look.field(e, "Uyarılan", String.valueOf(v.warned.get()));
        Look.field(e, "Servise sorulan", String.valueOf(v.asked.get()));
        List<String> free = v.allowed();
        if (!free.isEmpty()) {
            Look.wide(e, "İzinliler", Look.plain(Look.cut(String.join(", ", free), 900)));
        }
        if (!v.problem().isEmpty()) {
            Look.wide(e, "Sorun", Look.plain(v.problem()));
        }
        Look.footer(e, r.key.isEmpty() ? "Anahtar yok: günde 100 adres sorulabilir (vpn.yml > anahtar)" : "Ücretsiz anahtarla günde 1000 adres sorulabilir");
        return e;
    }
}
