package org.jestron.roseac.discord;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Discord Gateway v10: kimlik, kalp atisi, kopunca kaldigi yerden surdurme. Kendi is parcaciginda calisir. */
final class Gateway implements Runnable {

    /** Yeniden denemenin anlamsiz oldugu hata. */
    static final class Fatal extends IOException {
        Fatal(String m) {
            super(m);
        }
    }

    /** Baglanti durumunu dinleyen. */
    interface Watcher {
        void up(boolean resumed, JsonObject ready);

        void down(String why, boolean fatal);
    }

    private final Rest rest;
    private final String token;
    private final ScheduledExecutorService timer;
    private final Supplier<JsonObject> presence;
    private final IntSupplier intents;
    /** Discord mesaj icerigi iznini vermedi: onsuz devam edilir. */
    private volatile boolean denied;
    private final BiConsumer<String, JsonObject> events;
    private final Watcher watcher;

    private volatile WebSocket socket;
    private volatile boolean closed;
    private volatile boolean acked;
    private volatile JsonElement sequence;
    private volatile boolean ready;
    private String session;
    private String resumeUrl;
    private String url;
    private long wait = 1000;
    private ScheduledFuture<?> beat;
    /** Son kalp atisinin gidip gelme suresi (ms); olculmediyse -1. */
    volatile long ping = -1;
    private volatile long sent;
    /** Son baglanti ani. */
    volatile long since;
    /** Bu acilistaki kopma sayisi. */
    volatile int drops;

    Gateway(Rest rest, String token, ScheduledExecutorService timer, IntSupplier intents, Supplier<JsonObject> presence, BiConsumer<String, JsonObject> events, Watcher watcher) {
        this.rest = rest;
        this.token = token;
        this.timer = timer;
        this.intents = intents;
        this.presence = presence;
        this.events = events;
        this.watcher = watcher;
    }

    @Override
    public void run() {
        while (!closed) {
            String why;
            try {
                why = session();
            } catch (Fatal e) {
                watcher.down(e.getMessage(), true);
                return;
            } catch (IOException | RuntimeException e) {
                why = e instanceof IOException ? Http.why((IOException) e, since == 0) : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (!ready) {
                    // Surdurme adresi oluyse bastan baglanilir
                    resumeUrl = null;
                }
            } finally {
                stopBeat();
                WebSocket s = socket;
                if (s != null) {
                    s.close();
                }
            }
            if (closed) {
                return;
            }
            ready = false;
            drops++;
            watcher.down(why, false);
            try {
                Thread.sleep(wait + ThreadLocalRandom.current().nextLong(500));
            } catch (InterruptedException e) {
                return;
            }
            wait = Math.min(60_000, wait * 2);
        }
    }

    /** Tek baglanti; koptugunda nedenini dondurur. */
    private String session() throws IOException {
        boolean resume = session != null && resumeUrl != null;
        if (!resume && url == null) {
            Http.Reply r = rest.call("GET", "/gateway/bot", null);
            if (r.code == 401) {
                throw new Fatal("Token geçersiz. Discord Developer Portal > Bot > Reset Token ile yenisini alıp config.yml'ye yaz");
            }
            if (!r.ok()) {
                throw new IOException("Discord'a ulaşılamadı: " + r.error());
            }
            JsonObject limit = Json.child(r.json(), "session_start_limit");
            if (Json.number(limit, "remaining", 1) <= 0) {
                wait = Math.max(60_000, Json.number(limit, "reset_after", 60_000));
                throw new IOException("Günlük bağlantı sınırı doldu, " + wait / 60_000 + " dakika beklenecek");
            }
            url = Json.text(r.json(), "url");
        }
        if (!resume) {
            forget();
        }
        WebSocket ws = WebSocket.connect((resume ? resumeUrl : url) + "/?v=10&encoding=json", 15_000);
        socket = ws;
        if (closed) {
            return "kapatıldı";
        }
        acked = true;
        String text;
        while ((text = ws.read()) != null) {
            JsonElement e = Http.parse(text);
            if (e == null || !e.isJsonObject()) {
                continue;
            }
            JsonObject m = e.getAsJsonObject(), d = Json.child(m, "d");
            switch (Json.number(m, "op", -1)) {
                case 10: {
                    int every = Math.max(1000, Json.number(d, "heartbeat_interval", 41_250));
                    // Iki atis boyunca hic veri gelmezse baglanti olmustur
                    ws.silence(every * 2 + 10_000);
                    stopBeat();
                    beat = timer.scheduleAtFixedRate(() -> beat(ws), (long) (every * ThreadLocalRandom.current().nextDouble()), every, TimeUnit.MILLISECONDS);
                    send(ws, resume ? 6 : 2, resume ? Json.object("token", token, "session_id", session, "seq", sequence)
                            : Json.object("token", token, "intents", denied ? 0 : intents.getAsInt(), "presence", presence.get(),
                            "properties", Json.object("os", "linux", "browser", "RoseAC", "device", "RoseAC")));
                    break;
                }
                case 11:
                    acked = true;
                    ping = (System.nanoTime() - sent) / 1_000_000L;
                    break;
                case 1:
                    send(ws, 1, sequence);
                    break;
                case 7:
                    // Discord baglantiyi baska makineye tasiyor
                    wait = 200;
                    ws.close(4000);
                    return "yeniden bağlanılıyor";
                case 9:
                    if (!m.has("d") || !m.get("d").isJsonPrimitive() || !m.get("d").getAsBoolean()) {
                        forget();
                    }
                    wait = 1000 + ThreadLocalRandom.current().nextLong(4000);
                    ws.close(4000);
                    return "oturum yenileniyor";
                case 0: {
                    sequence = m.get("s");
                    String type = Json.text(m, "t");
                    if (type.equals("READY")) {
                        session = Json.text(d, "session_id");
                        resumeUrl = Json.text(d, "resume_gateway_url").isEmpty() ? url : Json.text(d, "resume_gateway_url");
                        up(false, d);
                    } else if (type.equals("RESUMED")) {
                        up(true, d);
                    } else {
                        events.accept(type, d);
                    }
                    break;
                }
                default:
                    break;
            }
        }
        return closing(ws);
    }

    private void up(boolean resumed, JsonObject d) {
        ready = true;
        wait = 1000;
        since = System.currentTimeMillis();
        watcher.up(resumed, d);
    }

    private void forget() {
        session = null;
        resumeUrl = null;
        sequence = null;
    }

    private String closing(WebSocket ws) throws Fatal {
        if (ws.closeCode == 4014 && !denied && intents.getAsInt() != 0) {
            denied = true;
            forget();
            wait = 200;
            return "oturum yenileniyor";
        }
        switch (ws.closeCode) {
            case 4004:
                throw new Fatal("Token geçersiz. Discord Developer Portal > Bot > Reset Token ile yenisini alıp config.yml'ye yaz");
            case 4010:
            case 4011:
            case 4012:
            case 4013:
            case 4014:
                throw new Fatal("Discord bağlantıyı kabul etmedi (" + ws.closeCode + " " + ws.closeReason + ")");
            case 1000:
            case 1001:
            case 4007:
            case 4009:
                forget();
                break;
            default:
                break;
        }
        return "bağlantı kapandı (" + ws.closeCode + ")";
    }

    private void beat(WebSocket ws) {
        try {
            if (!acked) {
                // Cevapsiz kalp atisi: baglanti gorunuste acik ama olu
                ws.close(4000);
                return;
            }
            acked = false;
            sent = System.nanoTime();
            send(ws, 1, sequence);
        } catch (IOException e) {
            ws.close();
        }
    }

    private void stopBeat() {
        if (beat != null) {
            beat.cancel(false);
            beat = null;
        }
    }

    private static void send(WebSocket ws, int op, JsonElement d) throws IOException {
        ws.send(Json.object("op", op, "d", d).toString());
    }

    /** Developer Portal'da "Message Content Intent" acilmamis mi. */
    boolean denied() {
        return denied;
    }

    /** Botun altindaki durum yazisini degistirir. */
    void present() {
        WebSocket ws = socket;
        if (ready && ws != null) {
            try {
                send(ws, 3, presence.get());
            } catch (IOException ignored) {
                // Yeniden baglaninca kimlikle birlikte gider
            }
        }
    }

    void close() {
        closed = true;
        ready = false;
        WebSocket ws = socket;
        if (ws != null) {
            ws.close(1000);
        }
    }
}
