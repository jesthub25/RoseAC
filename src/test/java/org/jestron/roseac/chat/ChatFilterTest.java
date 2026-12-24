package org.jestron.roseac.chat;

import org.jestron.roseac.config.ChatRules;
import org.jestron.roseac.config.ChatRulesTest;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Hazir sohbet.yml ile: kufur yakalanir, masum yazi hic takilmaz. */
public class ChatFilterTest {

    private final ChatRules rules = ChatRulesTest.shipped();
    private final ChatFilter f = rules.filter;

    @Test
    public void catchesSwearing() {
        for (String s : new String[]{"am", "AM", "am...", "am!", "sen bir piç misin", "PİÇ", "pi\u0307ç", "SİK", "göt,", "BOK", "orospu", "orospunun", "OROSPU", "siktir git", "amk", "aq ya"}) {
            assertNotNull(s, f.swear(s));
        }
        assertEquals("Ailevi Küfür", f.swear("orospu").reason);
        assertEquals(86_400_000L, f.swear("orospu").ms);
        assertEquals("Hakaret", f.swear("piç").reason);
    }

    @Test
    public void catchesDisguises() {
        for (String s : new String[]{"s.i.k", "s i k", "lan s i k !", "s-i-k", "s_i_k", "s1k", "$ik", "5ik", "s!k", "siiiik", "p1ç", "p.i.ç", "g0t", "g ö t", "b0k", "a.m.k", "a m k", "4mk", "0rospu", "or0spu",
                "o r o s p u", "oro.spu", "s\u200Bik", "s i k t i r", "siiiktir", "s\u0456k"}) {
            assertNotNull(s, f.swear(s));
        }
        assertNull("kapaliyken yalniz acik yazim", new ChatFilter(rules.filter.words(), java.util.Collections.emptyList(), java.util.Collections.emptyList(), false).swear("s.i.k"));
    }

    @Test
    public void plainKeyboardIsNotSwearing() {
        for (String s : new String[]{"cok sik giriyorum", "ne kadar sik oynuyorsun", "Daha SIK gel", "kafasina sik", "I am here", "i am afk", "am i lagging", "sik sik olur"}) {
            assertNull(s, f.swear(s));
        }
        assertNotNull(f.swear("cok sik giriyorum, siktir"));
        assertNotNull(f.swear("çok am"));
    }

    /** Ozel hazirlanmis kitap sunucuyu bekletemez. */
    @Test(timeout = 5000)
    public void hugeTextIsQuick() {
        for (String part : new String[]{" ", "a.", " .", "! ", "a!!!!", "[ ", "nokta ", "a-", "1.", "a"}) {
            StringBuilder b = new StringBuilder(" nokta .");
            while (b.length() < 100_000) {
                b.append(part);
            }
            String s = b.append('x').toString();
            f.swear(s);
            f.ad(s);
        }
        assertEquals("play.baska.com", f.ad("gel    play   .   baska   nokta   com"));
        assertEquals("d.e.f.g.h.baska.com", f.ad("a.b.c.d.e.f.g.h.baska.com").replaceFirst("^(?:[abc]\\.)+", ""));
    }

    @Test
    public void leavesInnocentTextAlone() {
        for (String s : new String[]{"arabam nerede", "sık sık geliyorum", "SIK DİŞİNİ", "sik sik geliyorum", "ama", "götür beni", "boksör", "klasik", "amâ", "am2", "", "merhaba", "enchanted book var mı",
                "book satan", "4m kaldı", "saat 5 a.m. gibi", "a.m", "1.21.4 sürümü", "o a b", "w a s d", "100k para", "x: 120 y: 64 z: -300", "s.a", "a.s", "sa as", "naber :)", "kook", "hmmm", "evettttt", "looool",
                "musik", "fizik", "basik", "bokser", "ambar", "amca", "amaç", "piknik", "göttingen", "sikke", "sikildim", "siklon", "o ne ya", "ok k", "k o l", "+1", "???", "gg wp", "p2w", "k4n", "s2k"}) {
            ChatFilter.Word w = f.swear(s);
            assertNull(s + " -> " + (w == null ? "" : w.text), w);
        }
    }

    @Test
    public void findsAds() {
        for (String s : new String[]{"oyna.baskasunucu.com gelin", "BASKASUNUCU.NET", "ip: 85.104.12.7", "85.104.12.7:25565", "play . sunucu . com", "sunucu(nokta)com", "sunucu [.] net", "sunucu nokta com", "https://discord.gg/abc",
                "sunucu.com.tr", "mc.sunucu.xyz!"}) {
            assertNotNull(s, f.ad(s));
        }
        for (String s : new String[]{"https://www.youtube.com/watch?v=1", "youtu.be/abc", "tamam. net konuş", "1.21.4", "1.21.11.300", "999.1.1.1", "saat 10.30", "x.y", "ali@gmail.com", "olur.com", "son nokta net değil", "bitti.", "3.5.2024"}) {
            if (s.equals("olur.com")) {
                assertNotNull(f.ad(s));
            } else {
                assertNull(s + " -> " + f.ad(s), f.ad(s));
            }
        }
    }

    @Test
    public void calmsShouting() {
        assertEquals("Herkes buraya gelsin", ChatFilter.calm("HERKES BURAYA GELSİN", 70, 10));
        assertEquals("ırmak ISI", "ırmak ISI", ChatFilter.calm("ırmak ISI", 70, 10));
        assertEquals("GG WP", ChatFilter.calm("GG WP", 70, 10));
        assertEquals("BAGIRMAK SERBEST", ChatFilter.calm("BAGIRMAK SERBEST", 0, 10));
    }

    @Test
    public void spam() {
        Talk t = new Talk();
        assertSame(Talk.Verdict.OK, t.check(0, "selam", rules));
        assertSame(Talk.Verdict.OK, t.check(6000, "Selam!", rules));
        assertSame(Talk.Verdict.SAME, t.check(12_000, "selam", rules));
        assertSame(Talk.Verdict.OK, t.check(18_000, "baska", rules));
        assertSame("yarim dakika sonra yeniden yazilir", Talk.Verdict.OK, t.check(60_000, "selam", rules));
        Talk u = new Talk();
        int blocked = 0;
        boolean muted = false;
        for (int i = 0; i < 20 && !muted; i++) {
            Talk.Verdict v = u.check(i * 200, "ileti " + i, rules);
            assertTrue(i + " " + v, i < 5 == (v == Talk.Verdict.OK));
            blocked += v == Talk.Verdict.FAST ? 1 : 0;
            muted = v == Talk.Verdict.MUTE;
        }
        assertTrue(muted);
        assertEquals(5, blocked);
        // Yavas mod
        u.sent(1000);
        assertEquals(5, u.left(1500, 5));
        assertEquals(4, u.left(2500, 5));
        assertEquals(0, u.left(6000, 5));
        assertEquals(0, u.left(1001, 0));
        assertFalse(u.idle(5000));
    }
}
