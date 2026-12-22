package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DiscordTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private interface Peer {
        void talk(Socket s, InputStream in, OutputStream out, int connection) throws Exception;
    }

    /** Her baglanti kendi is parcaciginda. */
    private static ServerSocket serve(Peer p) throws Exception {
        ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            for (int n = 0; ; n++) {
                int id = n;
                try {
                    Socket s = server.accept();
                    new Thread(() -> {
                        try (Socket x = s) {
                            p.talk(x, x.getInputStream(), x.getOutputStream(), id);
                        } catch (Exception ignored) {
                            // Istemci kapatti
                        }
                    }).start();
                } catch (Exception e) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
        return server;
    }

    private static List<String> head(InputStream in) throws Exception {
        List<String> out = new ArrayList<>();
        String l;
        while (!(l = Wire.line(in)).isEmpty()) {
            out.add(l);
        }
        return out;
    }

    private static void upgrade(InputStream in, OutputStream out) throws Exception {
        String key = "";
        for (String l : head(in)) {
            if (l.startsWith("Sec-WebSocket-Key: ")) {
                key = l.substring(19);
            }
        }
        out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + WebSocket.accept(key) + "\r\n\r\n").getBytes("ISO-8859-1"));
    }

    private static byte[] frame(int first, byte[] data) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(first);
        if (data.length < 126) {
            b.write(data.length);
        } else if (data.length < 65536) {
            b.write(126);
            b.write(data.length >> 8);
            b.write(data.length);
        } else {
            b.write(127);
            for (int i = 56; i >= 0; i -= 8) {
                b.write((int) ((long) data.length >> i));
            }
        }
        b.write(data, 0, data.length);
        return b.toByteArray();
    }

    /** Istemciden gelen cerceve: ilk bayt + cozulmus veri. Maskesizse hata. */
    private static byte[] receive(InputStream in) throws Exception {
        int first = in.read(), second = in.read();
        if (first < 0) {
            return null;
        }
        assertTrue("istemci maskelemeli", (second & 128) != 0);
        long n = second & 127;
        if (n == 126) {
            n = in.read() << 8 | in.read();
        } else if (n == 127) {
            n = 0;
            for (int i = 0; i < 8; i++) {
                n = n << 8 | in.read();
            }
        }
        byte[] mask = Wire.exactly(in, 4), data = Wire.exactly(in, (int) n), out = new byte[data.length + 1];
        out[0] = (byte) first;
        for (int i = 0; i < data.length; i++) {
            out[i + 1] = (byte) (data[i] ^ mask[i & 3]);
        }
        return out;
    }

    private static String repeat(char c, int n) {
        char[] a = new char[n];
        Arrays.fill(a, c);
        return new String(a);
    }

    @Test
    public void acceptKeyFromTheStandard() {
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", WebSocket.accept("dGhlIHNhbXBsZSBub25jZQ=="));
    }

    @Test(timeout = 20000)
    public void webSocketSizesFragmentsPingAndClose() throws Exception {
        LinkedBlockingQueue<byte[]> got = new LinkedBlockingQueue<>();
        String big = repeat('ğ', 50_000);
        try (ServerSocket server = serve((s, in, out, n) -> {
            upgrade(in, out);
            for (String t : new String[]{"kısa", repeat('a', 300), big}) {
                out.write(frame(0x81, t.getBytes(StandardCharsets.UTF_8)));
            }
            // Turkce harfin ortasindan bolunmus ileti, arada ping
            byte[] b = "gül".getBytes(StandardCharsets.UTF_8);
            out.write(frame(0x01, Arrays.copyOf(b, 2)));
            out.write(frame(0x89, new byte[]{7}));
            out.write(frame(0x80, Arrays.copyOfRange(b, 2, b.length)));
            for (int i = 0; i < 5; i++) {
                got.add(receive(in));
            }
            out.write(frame(0x88, new byte[]{(byte) (4004 >> 8), (byte) 4004, 'x'}));
            got.add(receive(in));
        })) {
            WebSocket ws = WebSocket.connect("ws://127.0.0.1:" + server.getLocalPort() + "/?v=10", 5000);
            assertEquals("kısa", ws.read());
            assertEquals(300, ws.read().length());
            assertEquals(big, ws.read());
            assertEquals("gül", ws.read());
            byte[] pong = got.poll(5, TimeUnit.SECONDS);
            assertEquals(0x8A, pong[0] & 255);
            assertEquals(7, pong[1]);
            for (String t : new String[]{"a", repeat('b', 126), repeat('c', 65535), repeat('d', 65536)}) {
                ws.send(t);
                byte[] r = got.poll(5, TimeUnit.SECONDS);
                assertEquals(0x81, r[0] & 255);
                assertEquals(t, new String(r, 1, r.length - 1, StandardCharsets.UTF_8));
            }
            assertNull(ws.read());
            assertEquals(4004, ws.closeCode);
            assertEquals("x", ws.closeReason);
            assertEquals(0x88, got.poll(5, TimeUnit.SECONDS)[0] & 255);
        }
    }

    @Test(timeout = 20000)
    public void patchReadsChunkedAndPlainBodies() throws Exception {
        LinkedBlockingQueue<String> seen = new LinkedBlockingQueue<>();
        try (ServerSocket server = serve((s, in, out, n) -> {
            List<String> h = head(in);
            int length = 0;
            for (String l : h) {
                length = l.toLowerCase().startsWith("content-length: ") ? Integer.parseInt(l.substring(16)) : length;
            }
            seen.add(h.get(0) + "|" + h.contains("Authorization: Bot gizli") + "|" + new String(Wire.exactly(in, length), StandardCharsets.UTF_8));
            String body = n == 0 ? "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\n{\"a\"\r\n3\r\n:1}\r\n0\r\n\r\n"
                    : n == 1 ? "HTTP/1.1 429 Too Many Requests\r\nRetry-After: 2\r\nContent-Length: 20\r\n\r\n{\"retry_after\": 0.5}" : "HTTP/1.1 204 No Content\r\n\r\n";
            out.write(body.getBytes(StandardCharsets.UTF_8));
            out.flush();
        })) {
            String url = "http://127.0.0.1:" + server.getLocalPort() + "/x?y=1";
            Http.Reply r = Http.send("PATCH", url, "gizli", "{\"ş\":2}");
            assertTrue(r.ok());
            assertEquals(1, Json.number(r.json(), "a", 0));
            assertEquals("PATCH /x?y=1 HTTP/1.1|true|{\"ş\":2}", seen.poll());
            r = Http.send("PATCH", url, "", "{}");
            assertEquals(429, r.code);
            assertEquals(600, r.retryAfter());
            assertTrue(seen.poll().contains("|false|"));
            r = Http.send("PATCH", url, "", "{}");
            assertEquals(204, r.code);
            assertEquals("", Json.text(r.json(), "yok"));
        }
    }

    /** Kimlik, kalp atisi, kopunca surdurme, gecersiz oturumda bastan baslama, yanlis belirtecte durma. */
    @Test(timeout = 30000)
    public void gatewayResumesAndGivesUpOnBadToken() throws Exception {
        List<String> ops = Collections.synchronizedList(new ArrayList<>());
        LinkedBlockingQueue<String> log = new LinkedBlockingQueue<>();
        int[] port = new int[1];
        ServerSocket server = serve((s, in, out, n) -> {
            // 0: REST, sonrakiler WebSocket
            if (n == 0) {
                head(in);
                String body = "{\"url\":\"ws://127.0.0.1:" + port[0] + "\",\"session_start_limit\":{\"remaining\":5}}";
                out.write(("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: " + body.length() + "\r\n\r\n" + body).getBytes(StandardCharsets.UTF_8));
                return;
            }
            upgrade(in, out);
            out.write(frame(0x81, "{\"op\":10,\"d\":{\"heartbeat_interval\":1000}}".getBytes()));
            int beats = 0;
            while (true) {
                byte[] b = receive(in);
                if (b == null || (b[0] & 15) == 8) {
                    return;
                }
                JsonObject o = Http.parse(new String(b, 1, b.length - 1, StandardCharsets.UTF_8)).getAsJsonObject();
                int op = Json.number(o, "op", -1);
                if (op == 1) {
                    out.write(frame(0x81, "{\"op\":11}".getBytes()));
                    if (n == 1 && ++beats == 2) {
                        out.write(frame(0x81, "{\"op\":0,\"t\":\"INTERACTION_CREATE\",\"s\":6,\"d\":{\"x\":1}}".getBytes()));
                        out.write(frame(0x81, "{\"op\":7,\"d\":null}".getBytes()));
                    }
                    continue;
                }
                ops.add(n + ":" + op + ":" + Json.text(Json.child(o, "d"), "session_id") + ":" + Json.text(Json.child(o, "d"), "seq"));
                if (n == 1) {
                    out.write(frame(0x81, ("{\"op\":0,\"t\":\"READY\",\"s\":5,\"d\":{\"session_id\":\"S\",\"resume_gateway_url\":\"ws://127.0.0.1:" + port[0] + "\"}}").getBytes()));
                } else if (n == 2) {
                    out.write(frame(0x81, "{\"op\":0,\"t\":\"RESUMED\",\"s\":7,\"d\":{}}".getBytes()));
                    out.write(frame(0x81, "{\"op\":9,\"d\":false}".getBytes()));
                } else {
                    out.write(frame(0x88, new byte[]{(byte) (4004 >> 8), (byte) 4004}));
                }
            }
        });
        port[0] = server.getLocalPort();
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        Gateway g = new Gateway(new Rest("http://127.0.0.1:" + port[0], "gizli"), "gizli", timer, JsonObject::new, (t, d) -> log.add(t + Json.number(d, "x", 0)), new Gateway.Watcher() {
            @Override
            public void up(boolean resumed, JsonObject ready) {
                log.add(resumed ? "surdu" : "hazir");
            }

            @Override
            public void down(String why, boolean fatal) {
                log.add(fatal ? "bitti" : "koptu");
                assertFalse(why.contains("gizli"));
            }
        });
        new Thread(g).start();
        for (String want : new String[]{"hazir", "INTERACTION_CREATE1", "koptu", "surdu", "koptu", "bitti"}) {
            assertEquals(want, log.poll(12, TimeUnit.SECONDS));
        }
        assertEquals(Arrays.asList("1:2::", "2:6:S:6", "3:2::"), ops);
        g.close();
        timer.shutdownNow();
        server.close();
    }

    /**
     * Gercek Discord ile el sikisma (yalniz CANLI_DISCORD=true iken): TLS, HTTP, WebSocket ve maskeli cerceveler kabul ediliyor mu.
     * Hesap gerekmez: anonim adres sorgusu, yetkisiz PATCH ve gecersiz kimlige gelen 4004 kapanisi.
     */
    @Test(timeout = 60000)
    public void realDiscordSpeaksTheSameLanguage() throws Exception {
        org.junit.Assume.assumeTrue("true".equals(System.getenv("CANLI_DISCORD")));
        Http.Reply r = Http.send("GET", "https://discord.com/api/v10/gateway", "", null);
        org.junit.Assume.assumeTrue("Discord'a ulasilamadi: " + r.code, r.ok());
        assertEquals("wss://gateway.discord.gg", Json.text(r.json(), "url"));
        r = Http.send("PATCH", "https://discord.com/api/v10/users/@me", "gecersiz", "{}");
        assertEquals(r.body, 401, r.code);
        WebSocket ws = WebSocket.connect("wss://gateway.discord.gg/?v=10&encoding=json", 15_000);
        JsonObject hello = Http.parse(ws.read()).getAsJsonObject();
        assertEquals(10, Json.number(hello, "op", -1));
        assertTrue(Json.number(Json.child(hello, "d"), "heartbeat_interval", 0) > 1000);
        ws.send(Json.object("op", 1, "d", null).toString());
        assertEquals(11, Json.number(Http.parse(ws.read()).getAsJsonObject(), "op", -1));
        ws.send(Json.object("op", 2, "d", Json.object("token", "gecersiz", "intents", 0, "properties", Json.object("os", "linux", "browser", "RoseAC", "device", "RoseAC"))).toString());
        while (ws.read() != null) {
            // Kapanisa kadar
        }
        assertEquals(4004, ws.closeCode);
        System.out.println("Gercek Discord: TLS, HTTP, WebSocket ve kapanis kodu tamam");
    }

    @Test
    public void linksAreOneTimeAndSurviveRestart() throws Exception {
        File f = new File(folder.getRoot(), "discord-hesaplar.yml");
        Links l = new Links(f);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        String first = l.code(a, "Ali"), code = l.code(a, "Ali");
        assertNull("eski kod gecersiz", l.redeem(first, "1", "ali"));
        assertEquals("Ali", l.redeem(" " + code.toLowerCase() + " ", "1", "ali").name);
        assertNull("tek kullanimlik", l.redeem(code, "2", "veli"));
        // Ayni Discord hesabi baska oyuncuya gecer
        assertNotNull(l.redeem(l.code(b, "Banu"), "1", "ali"));
        assertNull(l.of(a));
        Links again = new Links(f);
        assertEquals(1, again.size());
        assertEquals(b, again.of("1").player);
        // Baska Discord hesabina gecince eskisi bildirilir
        assertEquals("1", again.redeem(again.code(b, "Banu"), "9", "banu").previous);
        for (int i = 0; i < 5; i++) {
            assertNull(again.redeem("YANLIS", "7", "x"));
        }
        assertTrue(again.tooMany("7"));
        assertNull("dogru kod da kabul edilmez", again.redeem(again.code(a, "Ali"), "7", "x"));
        assertNotNull(again.remove(b));
        assertEquals(0, new Links(f).size());
    }

    @Test
    public void textIsHarmlessInDiscord() {
        assertEquals("\\_Ad\\_ @\u200beveryone \\*\\*x\\*\\*", Look.plain("_Ad_ @everyone **x**"));
        assertEquals("`a'b c`", Look.code("a`b\nc"));
        assertEquals("▰▰▰▰▰▱▱▱▱▱", Look.bar(10, 20));
        assertEquals("▰▰▰▰▰▰▰▰▰▰", Look.bar(99, 20));
        JsonObject m = Look.message(Look.embed("a", "b", 1), Look.suspectButtons("Ali"));
        assertEquals(0, Json.child(m, "allowed_mentions").getAsJsonArray("parse").size());
        assertTrue(m.toString().contains("rac|ban|Ali"));
    }
}
