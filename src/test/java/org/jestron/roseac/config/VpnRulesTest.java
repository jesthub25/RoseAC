package org.jestron.roseac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VpnRulesTest {

    private final List<String> said = new ArrayList<>();

    private VpnRules rules(String yaml) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                said.add(r.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return new VpnRules(y, log);
    }

    private static String shipped() throws Exception {
        return new String(Files.readAllBytes(Paths.get("src/main/resources/vpn.yml")), StandardCharsets.UTF_8);
    }

    @Test
    public void shippedFileIsClean() throws Exception {
        VpnRules r = rules(shipped());
        assertEquals(new ArrayList<String>(), said);
        assertEquals(VpnRules.Mode.ENGELLE, r.mode);
        assertEquals(VpnRules.Act.UYAR, r.hosting);
        assertEquals(VpnRules.Spare.YOK, r.spare);
        assertEquals(7 * 86_400_000L, r.veteran);
        assertEquals("", r.contact);
        assertFalse(r.passes("85.1.2.3"));
        assertFalse(r.trusts("Turk Telekom"));
    }

    @Test
    public void modeIsWrittenInPlace() throws Exception {
        List<String> next = YamlEditor.setTop(java.util.Arrays.asList(shipped().split("\n")), "mod", "uyar");
        assertEquals(VpnRules.Mode.UYAR, rules(String.join("\n", next)).mode);
        assertEquals(shipped().split("\n").length, next.size());
    }

    @Test
    public void rangesAndProviders() throws Exception {
        VpnRules r = rules(shipped().replace("izinli-adresler: []", "izinli-adresler: [\"85.10.20.0/24\", \"10.0.0.0/9\", \"1.2.3.4\", \"2a01:4f8::/32\", \"bozuk\", \"1.2.3.4/40\"]")
                .replace("izinli-saglayicilar: []", "izinli-saglayicilar: [\"turk telekom\", \"AS15897\"]"));
        for (String ip : new String[]{"85.10.20.0", "85.10.20.255", "10.127.0.1", "1.2.3.4", "2a01:4f8:9::1"}) {
            assertTrue(ip, r.passes(ip));
        }
        for (String ip : new String[]{"85.10.21.0", "10.128.0.1", "1.2.3.5", "2a01:4f9::1", "ornek.com"}) {
            assertFalse(ip, r.passes(ip));
        }
        assertEquals("anlasilmayan iki satir icin uyari", 2, said.size());
        assertTrue(r.trusts("Turk Telekom AS9121") && r.trusts("Vodafone Net AS15897"));
        assertFalse(r.trusts("M247 AS9009"));
    }

    @Test
    public void mistakesDoNotBlockAnyone() throws Exception {
        VpnRules r = rules("mod: bozuk\nyedek: iphub\neski-oyuncu: abc\nbekleme: 99\nonbellek: 0\nvekil: x\nveri-merkezi: engelle\n");
        assertEquals("yanlis yazim kimseyi atmasin", VpnRules.Mode.UYAR, r.mode);
        assertEquals("anahtarsiz iphub kapali", VpnRules.Spare.YOK, r.spare);
        assertEquals(8, r.wait);
        assertTrue(r.keep > 0);
        assertTrue(said.size() >= 4);
    }
}
