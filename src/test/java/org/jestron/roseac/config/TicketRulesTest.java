package org.jestron.roseac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.Assert.*;

public class TicketRulesTest {

    private static final Logger LOG = Logger.getAnonymousLogger();

    private static List<String> file(String name) throws Exception {
        return Files.readAllLines(new File("src/main/resources/" + name).toPath(), StandardCharsets.UTF_8);
    }

    private static YamlConfiguration yaml(List<String> lines) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", lines));
        return y;
    }

    @Test
    public void defaults() throws Exception {
        TicketRules r = new TicketRules(yaml(file("destek.yml")), LOG);
        assertTrue(r.active);
        assertFalse(r.ready());
        assertEquals(Arrays.asList("genel", "hile", "iade", "sohbet", "sikayet", "bug", "reklam"), new java.util.ArrayList<>(r.topics.keySet()));
        assertEquals("📦", r.topics.get("iade").emoji);
        assertEquals("Ne kaybettin, ne zaman, nasıl oldu?", r.topics.get("iade").hint);
        assertEquals(3, r.files);
        assertEquals(0, r.idle);
        assertEquals(new HashSet<>(Collections.singletonList("9")), r.viewers(null, new HashSet<>(Collections.singletonList("9"))));
    }

    @Test
    public void writes() throws Exception {
        List<String> a = file("destek.yml"), b = TicketRules.write(a, null, "gorecek-roller", TicketRules.list(Arrays.asList("111111111111111111", "222222222222222222")));
        b = TicketRules.write(b, "sikayet", "roller", TicketRules.list(Collections.singletonList("333333333333333333")));
        b = TicketRules.write(b, null, "panel-baslik", "\"A: \\\"b\\\" #c\"");
        assertEquals(a.size(), b.size());
        TicketRules r = new TicketRules(yaml(b), LOG);
        assertEquals("A: \"b\" #c", r.title);
        assertEquals(2, r.roles.size());
        assertEquals(Collections.singleton("333333333333333333"), r.viewers(r.topics.get("sikayet"), Collections.<String>emptySet()));
        assertEquals(2, r.viewers(r.topics.get("genel"), Collections.<String>emptySet()).size());
    }

    /** Alt alta yazilmis liste ve elle eklenmis, ayari eksik konu. */
    @Test
    public void writesOwnStyle() throws Exception {
        List<String> a = Arrays.asList("aktif: true", "gorecek-roller:", "  - \"111111111111111111\"", "  - \"222222222222222222\"", "panel-kanal: \"\"", "konular:", "  roller:", "    ad: Roller", "  vip:", "    ad: VIP");
        List<String> b = TicketRules.write(TicketRules.write(a, null, "gorecek-roller", "[]"), "vip", "roller", "[\"333333333333333333\"]");
        TicketRules r = new TicketRules(yaml(b), LOG);
        assertTrue(r.roles.isEmpty());
        assertTrue(r.topics.get("roller").roles.isEmpty());
        assertEquals(1, r.topics.get("vip").roles.size());
        try {
            TicketRules.write(a, "yok", "roller", "[]");
            fail();
        } catch (IllegalArgumentException expected) {
            // Olmayan konu
        }
    }

    @Test
    public void limits() throws Exception {
        LimitRules r = new LimitRules(yaml(file("yetki-siniri.yml")), LOG);
        assertTrue(r.active);
        assertEquals(10, r.base.of(LimitRules.Kind.BAN).get(0).count);
        assertEquals(86_400_000L, r.base.of(LimitRules.Kind.BAN).get(1).span);
        assertEquals(0, r.base.longest(LimitRules.Kind.BAN));
        assertNull(LimitRules.rule("on/1h"));
        assertNull(LimitRules.rule("10"));
        assertEquals(3_600_000L, LimitRules.rule("5 / h").span);
        assertEquals(LimitRules.OLDEST, LimitRules.rule("5/90d").span);
        r = new LimitRules(yaml(Arrays.asList("aktif: true", "ban: 3/1h, 9/1d", "mute: []", "gruplar:", "  rehber:", "    ban: [\"0/1h\"]", "    en-uzun-mute: 1d", "    discord-roller: [\"<@&111111111111111111>\"]")), LOG);
        assertEquals(2, r.base.of(LimitRules.Kind.BAN).size());
        assertTrue(r.base.of(LimitRules.Kind.MUTE).isEmpty());
        assertEquals(0, r.groups.get(0).of(LimitRules.Kind.BAN).get(0).count);
        assertEquals(86_400_000L, r.groups.get(0).longest(LimitRules.Kind.MUTE));
        assertTrue(r.groups.get(0).roles.contains("111111111111111111"));
    }
}
