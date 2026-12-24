package org.jestron.roseac.discord;

import com.google.gson.JsonObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.*;

public class SkinTest {

    private int warnings;

    private Skin skin(String yaml) throws Exception {
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                warnings++;
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return Skin.of(yaml, log);
    }

    private static JsonObject ban() {
        JsonObject e = Look.card("ban", "\uD83D\uDD28 Ali yasaklandı", "", Look.RED);
        Look.field(e, "Sebep", "X-Ray $1 {metin}");
        Look.field(e, "Süre", "7 gün");
        Look.footer(e, "Ban #12");
        Look.time(e, 0);
        return e;
    }

    /** Hazir dosya hicbir karti degistirmez. */
    @Test
    public void shippedChangesNothing() throws Exception {
        Skin s = skin(new String(Files.readAllBytes(new File("src/main/resources/discord-gorunum.yml").toPath()), StandardCharsets.UTF_8));
        assertEquals(0, warnings);
        JsonObject in = ban();
        assertEquals(in, s.card(in, "ban"));
        for (JsonObject row : new JsonObject[]{Look.suspectButtons("Ali"), Look.moreButtons("Ali")}) {
            row.getAsJsonArray("components").forEach(b -> assertEquals(b, s.button(b.getAsJsonObject())));
        }
        assertTrue(s.ids().contains("destek-talep"));
    }

    @Test
    public void template() throws Exception {
        Skin s = skin("renkler:\n  kirmizi: '#112233'\nalt-yazi: '{alt} | {ad}'\nkartlar:\n  ban:\n    baslik: 'BAN: {baslik}'\n    metin: \"**{Sebep}**\\n{Yok} {Süre}\"\n    gizle: ['Sebep']\n    adlar: { 'Süre': 'Ne kadar' }\n    resim: 'https://a.example/b.png'\nad-satiri: false\n");
        JsonObject o = s.card(ban(), "ban");
        assertEquals("BAN: \uD83D\uDD28 Ali yasaklandı", Json.text(o, "title"));
        assertEquals("**X-Ray $1 {metin}**\n{Yok} 7 gün", Json.text(o, "description"));
        assertEquals(0x112233, o.get("color").getAsInt());
        assertEquals(1, o.getAsJsonArray("fields").size());
        assertEquals("Ne kadar", Json.text(o.getAsJsonArray("fields").get(0).getAsJsonObject(), "name"));
        assertEquals("Ban #12 | RoseAC", Json.text(Json.child(o, "footer"), "text"));
        assertEquals("https://a.example/b.png", Json.text(Json.child(o, "image"), "url"));
        assertFalse(o.has("author"));
        assertEquals(0, warnings);
    }

    /** Discord bos ya da cok uzun karti reddeder; yanlis ayar botu susturmasin. */
    @Test
    public void neverInvalid() throws Exception {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 900; i++) {
            big.append("0123456789");
        }
        Skin s = skin("kartlar:\n  ban: { baslik: '', metin: '', gizle: ['*'] }\n  uyari: { baslik: '" + big + "', metin: '" + big + "', renk: mor, resim: 'dosya.png' }\ndugmeler:\n  at: { yazi: '', simge: 'x', renk: mor }\n");
        assertEquals(4, warnings);
        assertEquals("\uD83D\uDD28 Ali yasaklandı", Json.text(s.card(ban(), "ban"), "title"));
        JsonObject o = s.card(ban(), "uyari");
        assertTrue(Json.text(o, "title").length() <= 256);
        assertTrue(Json.text(o, "title").length() + Json.text(o, "description").length() < 6000);
        assertFalse(o.has("image"));
        JsonObject b = Look.button(Look.RED_BUTTON, "At", "\uD83D\uDC62", "at|Ali");
        assertEquals(b, s.button(b));
    }

    @Test
    public void wordsAndButtons() throws Exception {
        Skin s = skin("yazilar:\n  'Şüpheli:': 'Hile şüphesi:'\n  'Bekliyor...': 'Sırada'\ndugme-simgesi: false\ndugmeler:\n  destek-puan: { yazi: '{yazi} yıldız', renk: mavi }\n  destek-ustlen: { yazi: 'Ben bakıyorum' }\n");
        assertEquals("Hile şüphesi: Ali, Sırada", s.words("Şüpheli: Ali, Bekliyor..."));
        JsonObject b = s.button(Look.button(Look.GRAY_BUTTON, "4", "\u2B50", "destek|12|puan4"));
        assertEquals("4 yıldız", Json.text(b, "label"));
        assertEquals(1, b.get("style").getAsInt());
        assertFalse(b.has("emoji"));
        assertEquals("rac|destek|12|puan4", Json.text(b, "custom_id"));
        assertEquals("Ben bakıyorum", Json.text(s.button(Look.button(3, "Üstlen", "\u270B", "destek|12|ustlen")), "label"));
        assertEquals("Kapat", Json.text(s.button(Look.button(4, "Kapat", "\uD83D\uDD12", "destek|12|kapat")), "label"));
    }
}
