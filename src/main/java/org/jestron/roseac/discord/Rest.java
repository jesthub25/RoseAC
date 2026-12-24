package org.jestron.roseac.discord;

import com.google.gson.JsonElement;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Botun Discord REST istekleri: hiz siniri basliklarina uyar, sinira takilinca bekleyip yeniden dener. */
final class Rest {

    final String api;
    private final String token;
    private final Map<String, Long> blocked = new ConcurrentHashMap<>();
    private volatile long everything;

    Rest(String api, String token) {
        this.api = api;
        this.token = token;
    }

    /** Ayni sinira giren istekler: kanal ayri, ileti numarasi ortak. */
    private static String route(String method, String path) {
        return method + " " + path.replaceAll("(messages|members|roles)/\\d+(?:/reactions/.*)?", "$1/x");
    }

    Http.Reply call(String method, String path, JsonElement body) throws IOException {
        return call(method, path, body, null);
    }

    Http.Reply call(String method, String path, JsonElement body, Http.Attachment file) throws IOException {
        String route = route(method, path);
        // Sohbet webhook'u adiyla bulunur, degismesin
        JsonElement sent = body == null || path.matches("/channels/\\d+/webhooks") ? body : Look.brand(body);
        for (int attempt = 0; ; attempt++) {
            pause(Math.max(everything, blocked.getOrDefault(route, 0L)) - System.currentTimeMillis());
            Http.Reply r = Http.send(method, api + path, token, sent == null ? method.equals("PUT") ? "{}" : null : sent.toString(), file);
            if (r.code == 429 && attempt < 4) {
                long until = System.currentTimeMillis() + r.retryAfter();
                if (r.headers.containsKey("x-ratelimit-global")) {
                    everything = until;
                } else {
                    blocked.put(route, until);
                }
                continue;
            }
            if (r.code >= 500 && attempt < 2) {
                pause(1000L << attempt);
                continue;
            }
            if ("0".equals(r.headers.get("x-ratelimit-remaining"))) {
                try {
                    blocked.put(route, System.currentTimeMillis() + (long) (Double.parseDouble(r.headers.getOrDefault("x-ratelimit-reset-after", "1")) * 1000) + 50);
                } catch (NumberFormatException ignored) {
                    // Baslik bozuksa 429 gelince beklenir
                }
            }
            return r;
        }
    }

    private static void pause(long ms) throws IOException {
        if (ms <= 0) {
            return;
        }
        if (ms > 120_000) {
            throw new IOException("Discord hız sınırı: " + ms / 1000 + " sn beklenmeli");
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("durduruldu");
        }
    }
}
