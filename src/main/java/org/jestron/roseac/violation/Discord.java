package org.jestron.roseac.violation;

import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.config.Settings;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Discord webhook: uyarilar ve cezalar ayri kuyrukta, 3 saniyede bir en fazla 10'ar mesaj halinde gider. */
public final class Discord {

    private final RoseAC plugin;
    private final Settings settings;
    private final Deque<String> alerts = new ArrayDeque<>();
    private final Deque<String> punishments = new ArrayDeque<>();
    private final ScheduledExecutorService worker;
    private long pauseUntil;
    private long lastError;

    public Discord(RoseAC plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
        if (settings.discord) {
            worker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "RoseAC-discord");
                t.setDaemon(true);
                return t;
            });
            worker.scheduleWithFixedDelay(this::flush, 3, 3, TimeUnit.SECONDS);
        } else {
            worker = null;
        }
    }

    void violation(Violations.Record r) {
        add(alerts, settings.alertWebhook, embed(r, r.check + " - VL " + Alerts.number(r.vl) + "/" + Alerts.number(r.limit), r.description, 0xF5A623));
    }

    void punishment(Violations.Record r, String kind, String reason) {
        add(punishments, settings.punishWebhook, embed(r, kind + " (" + r.check + ")", reason, 0xE0245E));
    }

    /** Ayarli kanallara deneme mesaji gonderir. */
    public boolean test() {
        if (worker == null) {
            return false;
        }
        String text = "{\"title\":\"RoseAC\",\"description\":\"%s\",\"color\":5025616}";
        if (!settings.alertWebhook.isEmpty()) {
            add(alerts, settings.alertWebhook, String.format(text, "Uyarılar bu kanala gelecek."));
        }
        if (!settings.punishWebhook.isEmpty()) {
            add(punishments, settings.punishWebhook, String.format(text, "Atılma ve ban kayıtları bu kanala gelecek."));
        }
        return true;
    }

    private void add(Deque<String> queue, String url, String embed) {
        if (worker == null || url.isEmpty()) {
            return;
        }
        synchronized (queue) {
            if (queue.size() < 200) {
                queue.add(embed);
            }
        }
    }

    private static String embed(Violations.Record r, String title, String text, int color) {
        return "{\"title\":" + quote(r.player + " | " + title) + ",\"description\":" + quote(text + "\n`" + r.detail + "`") + ",\"color\":" + color
                + ",\"footer\":{\"text\":" + quote(String.format(Locale.ROOT, "ping %d ms | TPS %.1f | %s | %s %d %d %d",
                r.ping, r.tps, ClientName.of(r.protocol), r.world, r.x, r.y, r.z)) + "}}";
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') {
                b.append('\\').append(c);
            } else if (c == '\n') {
                b.append("\\n");
            } else if (c < 32) {
                b.append(' ');
            } else {
                b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private void flush() {
        // Cezalar once: Discord sinirina takilinca uyarilar bekler.
        flush(punishments, settings.punishWebhook, settings.discordPing);
        flush(alerts, settings.alertWebhook, "");
    }

    private void flush(Deque<String> queue, String url, String ping) {
        if (System.currentTimeMillis() < pauseUntil) {
            return;
        }
        List<String> part = new ArrayList<>();
        synchronized (queue) {
            while (!queue.isEmpty() && part.size() < 10) {
                part.add(queue.poll());
            }
        }
        if (part.isEmpty()) {
            return;
        }
        try {
            int code = post(url, body(part, ping));
            if (code == 429) {
                pauseUntil = System.currentTimeMillis() + 15_000;
                synchronized (queue) {
                    for (int i = part.size() - 1; i >= 0; i--) {
                        queue.addFirst(part.get(i));
                    }
                }
            } else if (code >= 300) {
                error("HTTP " + code + (code == 401 || code == 404 ? " (webhook adresi yanlış ya da silinmiş)" : ""));
            }
        } catch (IOException | RuntimeException e) {
            error(e.getMessage());
        }
    }

    private String body(List<String> embeds, String ping) {
        return "{\"username\":" + quote(settings.discordName.isEmpty() ? "RoseAC" : settings.discordName)
                + (settings.discordAvatar.isEmpty() ? "" : ",\"avatar_url\":" + quote(settings.discordAvatar))
                + (ping.isEmpty() ? "" : ",\"content\":" + quote(ping))
                + ",\"allowed_mentions\":{\"parse\":" + (ping.isEmpty() ? "[]" : "[\"everyone\",\"roles\"]") + "},\"embeds\":[" + String.join(",", embeds) + "]}";
    }

    private static int post(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("User-Agent", "RoseAC");
        try (OutputStream o = c.getOutputStream()) {
            o.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        c.disconnect();
        return code;
    }

    private void error(String m) {
        long now = System.currentTimeMillis();
        if (now - lastError > 300_000) {
            lastError = now;
            plugin.getLogger().warning("Discord webhook gönderilemedi: " + m);
        }
    }

    public void close() {
        if (worker != null) {
            worker.execute(this::flush);
            worker.shutdown();
            try {
                worker.awaitTermination(4, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
