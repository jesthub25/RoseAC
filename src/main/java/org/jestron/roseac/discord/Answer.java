package org.jestron.roseac.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;

/** Tek etkilesimin cevabi. Discord 3 saniye bekler: is uzarsa once "dusunuyor" denir, sonuc sonra o iletiye yazilir. */
final class Answer {

    private final String callback;
    private final String original;
    /** Yalniz soran gorur. */
    private final boolean hidden;
    /** Dugmenin bagli oldugu ileti yenilensin (gecmis sayfalari). */
    private final boolean update;
    private boolean deferred;
    private boolean done;

    Answer(String api, String app, JsonObject i, boolean hidden, boolean update) {
        String token = Json.text(i, "token");
        this.callback = api + "/interactions/" + Json.text(i, "id") + "/" + token + "/callback";
        this.original = api + "/webhooks/" + app + "/" + token + "/messages/@original";
        this.hidden = hidden;
        this.update = update;
    }

    private void callback(int type, JsonObject data, Http.Attachment file) throws IOException {
        JsonObject o = Json.object("type", type);
        if (data != null) {
            o.add("data", data);
        }
        send("POST", callback, Look.brand(o).toString(), file);
    }

    /** Discord yogunsa ya da "yavas" derse kisa araliklarla yeniden dener; cevap kaybolmasin. */
    private static void send(String method, String url, String json, Http.Attachment file) throws IOException {
        for (int i = 0; ; i++) {
            Http.Reply r = Http.send(method, url, "", json, file);
            if (r.ok()) {
                return;
            }
            if (i == 3 || r.code != 429 && r.code < 500) {
                throw new Refused(r);
            }
            try {
                Thread.sleep(r.code == 429 ? Math.min(5000, r.retryAfter()) : 400L << i);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("durduruldu");
            }
        }
    }

    /** Discord cevabi kabul etmedi. */
    static final class Refused extends IOException {
        Refused(Http.Reply r) {
            super(r.error());
        }
    }

    /** Sonuc hala hazir degilse sure kazanir. */
    synchronized void defer() {
        if (done || deferred) {
            return;
        }
        deferred = true;
        try {
            callback(update ? 6 : 5, update || !hidden ? null : Json.object("flags", 64), null);
        } catch (IOException ignored) {
            // Sonuc gonderilirken yeniden denenir
        }
    }

    void message(JsonObject m) throws IOException {
        message(m, null);
    }

    /** @param file ek dosya; yoksa null */
    synchronized void message(JsonObject m, Http.Attachment file) throws IOException {
        if (done) {
            return;
        }
        done = true;
        if (deferred) {
            send("PATCH", original, Look.brand(m).toString(), file);
            return;
        }
        if (hidden && !update) {
            m.addProperty("flags", 64);
        }
        callback(update ? 7 : 4, m, file);
    }

    void text(String title, String text, int color) throws IOException {
        message(Look.message(Look.embed(title, text, color)));
    }

    synchronized void modal(JsonObject modal) throws IOException {
        if (!done && !deferred) {
            done = true;
            callback(9, modal, null);
        }
    }

    synchronized void choices(JsonArray choices) throws IOException {
        if (!done) {
            done = true;
            callback(8, Json.object("choices", choices), null);
        }
    }
}
