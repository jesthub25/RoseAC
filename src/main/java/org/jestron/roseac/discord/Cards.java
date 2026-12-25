package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Violations;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Supheli basina tek canli ileti: yeni isaretler ayni iletiyi gunceller, kanal dolmaz. 10 dakika sonra gelen isaret yeni ileti acar.
 * Gonderme isi botun arka plan is parcaciginda yapilir.
 */
final class Cards {

    private static final long LIFE = 600_000L;
    /** Ayni iletiyi duzenlemeler arasi en az sure. */
    private static final long GAP = 3000L;
    private static final int MAX_LINES = 8;
    private static final int MAX_NOTES = 6;

    private static final class Line {
        double vl;
        double limit;
        int count;
        String detail;
    }

    private static final class Card {
        final long opened = System.currentTimeMillis();
        Violations.Record last;
        final Map<String, Line> lines = new LinkedHashMap<>();
        final List<String> notes = new ArrayList<>();
        String message;
        long sent;
        boolean dirty;
        boolean punished;
    }

    private final RoseAC plugin;
    private final Rest rest;
    private final Map<String, Card> cards = new HashMap<>();

    Cards(RoseAC plugin, Rest rest) {
        this.plugin = plugin;
        this.rest = rest;
    }

    void violation(Violations.Record r, int count) {
        synchronized (cards) {
            Card c = cards.get(r.uuid);
            if (c == null || r.time - c.opened > LIFE) {
                if (cards.size() > 300) {
                    return;
                }
                c = new Card();
                cards.put(r.uuid, c);
            }
            c.last = r;
            // En son isaretlenen koruma sona gecer
            Line l = c.lines.remove(r.check);
            if (l == null) {
                l = new Line();
            }
            l.vl = r.vl;
            l.limit = r.limit;
            l.count += Math.max(1, count);
            l.detail = r.detail;
            c.lines.put(r.check, l);
            c.dirty = true;
        }
    }

    /** Oyuncunun acik kartina not duser (dondurma, atma, ceza); kart yoksa bir sey olmaz. */
    void note(String player, String text, boolean punished) {
        synchronized (cards) {
            for (Card c : cards.values()) {
                if (c.last.player.equalsIgnoreCase(player)) {
                    c.notes.add("<t:" + System.currentTimeMillis() / 1000 + ":T> " + text);
                    if (c.notes.size() > MAX_NOTES) {
                        c.notes.remove(0);
                    }
                    c.punished |= punished;
                    c.dirty = true;
                }
            }
        }
    }

    /**
     * Bekleyenleri yollar.
     *
     * @return kanala yazilamiyorsa hata aciklamasi, yoksa null
     */
    String flush(Settings s, boolean everything) throws IOException {
        List<Card> work = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (cards) {
            for (Card c : cards.values()) {
                if (c.dirty && (everything || now - c.sent >= GAP)) {
                    work.add(c);
                }
            }
            cards.values().removeIf(c -> !c.dirty && now - c.opened > LIFE);
        }
        String error = null;
        for (Card c : work) {
            JsonObject body;
            synchronized (cards) {
                body = draw(s, c);
                c.dirty = false;
                c.sent = System.currentTimeMillis();
            }
            String path = "/channels/" + s.botAlertChannel + "/messages";
            Http.Reply r = null;
            try {
                if (c.message != null) {
                    r = rest.call("PATCH", path + "/" + c.message, body);
                    if (r.code == 404) {
                        // Ileti elle silinmis
                        c.message = null;
                    }
                }
                if (c.message == null) {
                    r = rest.call("POST", path, body);
                    if (r.ok()) {
                        c.message = Json.text(r.json(), "id");
                    }
                }
            } catch (IOException e) {
                synchronized (cards) {
                    c.dirty = true;
                }
                throw e;
            }
            if (r != null && !r.ok()) {
                if (r.code == 400) {
                    // Yalniz bu kart kabul edilmedi: digerleri beklemesin
                    error = r.error();
                    continue;
                }
                synchronized (cards) {
                    // Izin duzelince gitsin
                    c.dirty = true;
                }
                return r.error();
            }
        }
        return error;
    }

    private JsonObject draw(Settings s, Card c) {
        Violations.Record r = c.last;
        double worst = 0;
        StringBuilder b = new StringBuilder();
        int skip = c.lines.size() - MAX_LINES;
        for (Map.Entry<String, Line> e : c.lines.entrySet()) {
            Line l = e.getValue();
            worst = Math.max(worst, l.limit <= 0 ? 0 : l.vl / l.limit);
            if (skip-- > 0) {
                continue;
            }
            b.append("**").append(Look.plain(e.getKey())).append("** ").append(Look.bar(l.vl, l.limit)).append(" VL ").append(Alerts.number(l.vl)).append('/')
                    .append(Alerts.number(l.limit)).append(" \u00d7").append(l.count).append('\n').append(Look.code(Look.cut(l.detail, 150))).append('\n');
        }
        if (!c.notes.isEmpty()) {
            b.append('\n').append(String.join("\n", c.notes));
        }
        JsonObject embed = Look.card("uyari", "Şüpheli: " + Look.plain(r.player), b.toString(), c.punished ? Look.DARK : worst >= 0.7 ? Look.RED : Look.AMBER);
        Look.head(embed, s, r.player, r.uuid);
        Look.facts(embed, r);
        Look.footer(embed, "RoseAC " + plugin.getDescription().getVersion() + " • düzey " + plugin.checks().level);
        Look.time(embed, r.time);
        return s.botButtons ? Look.message(embed, Look.suspectButtons(r.player), Look.moreButtons(r.player)) : Look.message(embed);
    }
}
