package org.jestron.roseac.chat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.jestron.roseac.config.ChatRules;
import org.jestron.roseac.config.ChatRulesTest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Sahte bir API sunucusuyla. */
public class JudgeTest {

    private final LinkedBlockingQueue<JsonObject> asked = new LinkedBlockingQueue<>();
    private volatile int status = 200;
    private volatile String verdict = "TEMIZ";
    private volatile String key;
    private HttpServer server;
    private Judge judge;
    private ChatRules rules;

    @Before
    public void open() throws Exception {
        rules = ChatRulesTest.shipped("yapay-zeka", "  aktif: false", "  aktif: true", "  anahtar: \"\"", "  anahtar: \"deneme\"");
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            for (int c = x.getRequestBody().read(); c >= 0; c = x.getRequestBody().read()) {
                b.write(c);
            }
            key = x.getRequestHeaders().getFirst("x-api-key");
            asked.add(new JsonParser().parse(new String(b.toByteArray(), StandardCharsets.UTF_8)).getAsJsonObject());
            JsonObject text = new JsonObject();
            text.addProperty("type", "text");
            text.addProperty("text", verdict);
            byte[] out = ("{\"content\":[" + text + "]}").getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        server.start();
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        judge = new Judge(log, "http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    @After
    public void close() {
        judge.close();
        server.stop(0);
    }

    @Test
    public void onlyListedWordsArePunished() throws Exception {
        assertTrue(rules.judge);
        verdict = "TESPIT:piç";
        assertEquals("Hakaret", judge.decide(rules, "p!!c \"x\" \\").reason);
        JsonObject sent = asked.poll(1, TimeUnit.SECONDS);
        assertEquals("deneme", key);
        assertEquals("claude-haiku-5-5", sent.get("model").getAsString());
        assertEquals("<mesaj>p!!c \"x\" \\</mesaj>", sent.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString());
        verdict = "TESPIT: \"orospu\"\n";
        assertEquals("Ailevi Küfür", judge.decide(rules, "0r0spu").reason);
        verdict = "TESPIT:listede-yok";
        assertNull(judge.decide(rules, "merhaba"));
        verdict = "TEMIZ";
        assertNull(judge.decide(rules, "merhaba"));
    }

    @Test
    public void chatIsNotHeldUp() throws Exception {
        verdict = "TESPIT:sik";
        LinkedBlockingQueue<String> out = new LinkedBlockingQueue<>();
        judge.ask(rules, "se1am dostum", w -> out.add(w.text));
        assertEquals("sik", out.poll(5, TimeUnit.SECONDS));
        asked.clear();
        judge.ask(rules, ":)", w -> out.add(w.text));
        judge.ask(ChatRulesTest.shipped(), "kapali", w -> out.add(w.text));
        assertNull(asked.poll(300, TimeUnit.MILLISECONDS));
    }

    @Test
    public void brokenServiceIsLeftAlone() {
        status = 500;
        assertNull(judge.decide(rules, "bir"));
        assertNull(judge.decide(rules, "iki"));
        assertEquals(1, asked.size());
        assertFalse(asked.isEmpty());
    }
}
