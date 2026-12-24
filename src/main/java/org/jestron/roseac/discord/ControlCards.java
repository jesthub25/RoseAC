package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.control.Session;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hile kontrolu basina tek canli kart (rapor kanali): durum, kalan sure ve dugmeler. Kontrol Discord'dan yurutuluyorsa oyuncunun
 * yazdiklari da ayri iletiler halinde duser. Gonderme isi botun arka plan is parcaciginda yapilir.
 */
final class ControlCards {

    /** Ayni karti duzenlemeler arasi en az sure. */
    private static final long GAP = 2000L;
    private static final int MAX_LINES = 40;

    private static final class Card {
        String message;
        boolean dirty = true;
        long sent;
        final List<String> chat = new ArrayList<>();
        final List<JsonObject> pings = new ArrayList<>();
    }

    private final Rest rest;
    private final Map<Session, Card> cards = new LinkedHashMap<>();

    ControlCards(Rest rest) {
        this.rest = rest;
    }

    void changed(Session s) {
        synchronized (cards) {
            cards.computeIfAbsent(s, k -> new Card()).dirty = true;
            if (cards.size() > 50) {
                // Kanala uzun suredir yazilamiyor
                cards.remove(cards.keySet().iterator().next());
            }
        }
    }

    void chat(Session s, String text) {
        synchronized (cards) {
            List<String> c = cards.computeIfAbsent(s, k -> new Card()).chat;
            if (c.size() < MAX_LINES) {
                c.add(Look.plain(Look.cut(text, 300)));
            }
        }
    }

    void ping(Session s, String text, boolean code) {
        JsonObject m = Look.message(Look.card("kontrol", "Kontrol: " + Look.plain(s.name), Look.plain(text), Look.AMBER),
                code ? Look.row(button(s, Look.GREEN_BUTTON, "Kodu göster", "\uD83D\uDD11", "kodugoster"), reply(s)) : Look.row(reply(s)));
        m.addProperty("content", "<@" + s.remote() + ">");
        m.add("allowed_mentions", Json.object("users", Json.array(s.remote())));
        synchronized (cards) {
            List<JsonObject> all = cards.computeIfAbsent(s, k -> new Card()).pings;
            // Surekli girip cikan oyuncu etiket yagdirmasin
            if (all.size() < 3) {
                all.add(m);
            }
        }
    }

    /**
     * Bekleyenleri yollar.
     *
     * @return kanala yazilamiyorsa hata aciklamasi, yoksa null
     */
    String flush(Settings settings, boolean everything) throws IOException {
        long now = System.currentTimeMillis();
        Map<Session, Card> work = new LinkedHashMap<>();
        synchronized (cards) {
            cards.forEach((s, c) -> {
                if (everything || c.sent == 0 || s.result() != null || !c.pings.isEmpty() || now - c.sent >= GAP && (c.dirty || !c.chat.isEmpty())) {
                    work.put(s, c);
                }
            });
        }
        String path = "/channels/" + settings.reportChannel + "/messages", error = null;
        for (Map.Entry<Session, Card> e : work.entrySet()) {
            Session s = e.getKey();
            Card c = e.getValue();
            List<JsonObject> send = new ArrayList<>();
            boolean dirty, over;
            synchronized (cards) {
                if (!c.chat.isEmpty()) {
                    send.add(Look.message(Look.card("kontrol", "\uD83D\uDCAC " + Look.plain(s.name), String.join("\n", c.chat), Look.DARK), Look.row(reply(s))));
                    c.chat.clear();
                }
                send.addAll(c.pings);
                c.pings.clear();
                dirty = c.dirty;
                c.dirty = false;
                over = s.result() != null;
                c.sent = now;
            }
            if (dirty) {
                JsonObject body = card(settings, s);
                Http.Reply r = c.message == null ? null : rest.call("PATCH", path + "/" + c.message, body);
                if (r == null || r.code == 404) {
                    r = rest.call("POST", path, body);
                    c.message = r.ok() ? Json.text(r.json(), "id") : null;
                }
                error = r.ok() ? error : r.error();
            }
            for (JsonObject m : send) {
                Http.Reply r = rest.call("POST", path, m);
                error = r.ok() ? error : r.error();
            }
            if (over) {
                synchronized (cards) {
                    if (!c.dirty) {
                        cards.remove(s);
                    }
                }
            }
        }
        return error;
    }

    // ------------------------------------------------------------------ gorunus

    private static JsonObject button(Session s, int style, String label, String emoji, String what) {
        return Look.button(style, label, emoji, "kontrol|" + s.name + "|" + what);
    }

    private static JsonObject reply(Session s) {
        return button(s, Look.BLUE_BUTTON, "Mesaj yaz", "\u2709\uFE0F", "mesaj");
    }

    static JsonObject embed(Settings settings, Session s) {
        String state, until = " <t:" + (System.currentTimeMillis() / 1000 + s.left()) + ":R>";
        int color = Look.AMBER;
        if (s.result() != null) {
            state = (s.cleared() ? "\u2705 " : s.cancelled() ? "\u2716\uFE0F " : "\uD83D\uDD28 ") + Look.plain(s.result());
            color = s.cleared() ? Look.GREEN : s.cancelled() ? Look.GRAY : Look.RED;
        } else if (!s.attended()) {
            state = "\u23F8\uFE0F Yetkili oyundan çıktı, süre durdu. Karttan ya da `/kontrol baslat` ile devralabilirsin.";
        } else if (Bukkit.getPlayer(s.player) == null) {
            state = s.mayLeave() || s.kicked() ? "\uD83D\uDEAA Oyuncu oyunda değil, karar yetkilide" : "\u26A0\uFE0F Oyuncu çıktı, dönmezse yasaklanacak";
        } else if (s.calling()) {
            state = "\uD83D\uDCE3 `/kontrol` ya da `/itiraf` yazması bekleniyor" + until;
        } else if (s.waiting()) {
            state = "\u231B AnyDesk kodu bekleniyor" + until;
        } else {
            state = s.code() == null ? "\uD83D\uDD0E Süre durduruldu, inceleniyor" : "\uD83D\uDD0E Kod geldi, süre durdu, inceleniyor";
        }
        JsonObject e = Look.card("kontrol", (s.result() == null ? "Hile kontrolü: " : "Kontrol bitti: ") + Look.plain(s.name), state, color);
        Look.head(e, settings, s.name, s.player.toString());
        Look.field(e, "Yetkili", Look.plain(s.staffName) + (s.remote() == null ? "" : " (Discord)"));
        Look.field(e, "Alan", Look.plain(s.area()));
        if (!s.past().isEmpty()) {
            Look.field(e, "Önceki kontroller", Look.plain(s.past()));
        }
        Look.time(e, s.started);
        return e;
    }

    private static JsonObject card(Settings settings, Session s) {
        JsonObject e = embed(settings, s);
        if (s.result() != null || !settings.botButtons) {
            return Look.message(e);
        }
        List<Object> first = new ArrayList<>();
        if (s.remote() == null && !s.attended()) {
            first.add(button(s, Look.BLUE_BUTTON, "Devral", "\uD83D\uDC40", "baslat"));
        }
        if (s.code() != null) {
            first.add(button(s, Look.GREEN_BUTTON, "Kodu göster", "\uD83D\uDD11", "kodugoster"));
        }
        first.add(s.waiting() ? button(s, Look.GRAY_BUTTON, "Kod geldi say", "\u23F8\uFE0F", "kodgeldi") : button(s, Look.GRAY_BUTTON, "Kodu yeniden iste", "\uD83D\uDD01", "kodiste"));
        if (s.waiting()) {
            first.add(button(s, Look.GRAY_BUTTON, "+1 dakika", "\u23F1\uFE0F", "sure"));
        }
        first.add(button(s, Look.GRAY_BUTTON, s.mayLeave() ? "Çıkış iznini kaldır" : "Çıkış izni ver", "\uD83D\uDEAA", "izin"));
        return Look.message(e, Look.row(first.toArray()), Look.row(reply(s), button(s, Look.GREEN_BUTTON, "Temiz", "\u2705", "temizsor"),
                button(s, Look.RED_BUTTON, "Yasakla", "\uD83D\uDD28", "ban"), button(s, Look.GRAY_BUTTON, "İptal", "\u2716\uFE0F", "iptalsor"),
                Look.button(Look.GRAY_BUTTON, "Profil", "\uD83D\uDC64", "profil|" + s.name)));
    }
}
