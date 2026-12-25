package org.jestron.roseac.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FightRulesTest {

    private final List<String> said = new ArrayList<>();

    private FightRules rules(String yaml) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(getClass().getResourceAsStream("/savas.yml"), StandardCharsets.UTF_8)));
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
        return new FightRules(y, log);
    }

    @Test
    public void shippedFileIsClean() throws Exception {
        FightRules r = rules("");
        assertEquals(said.toString(), 0, said.size());
        assertTrue(r.active && r.clans && r.arenas && r.kill && !r.killKicked);
        assertEquals(15_000, r.span);
        assertEquals(7 * 86_400_000L, r.memory);
        assertEquals(FightRules.Show.EKRAN, r.show);
        assertEquals(2, r.scatter, 0);
        assertTrue(r.saveVoid);
        assertEquals(0.5, rules("esya-yaricapi: 0,5").scatter, 0);
        assertEquals(0, rules("esya-yaricapi: 0").scatter, 0);
        assertEquals(-1, rules("esya-yaricapi: Kapalı").scatter, 0);
        assertEquals(0, said.size());
        assertEquals(10, rules("esya-yaricapi: 50").scatter, 0);
        assertEquals(2, rules("esya-yaricapi: cok").scatter, 0);
        assertEquals(2, said.size());
    }

    @Test
    public void blockedCommands() throws Exception {
        FightRules r = rules("yasak-komutlar: [\"/Home\", \"klan  ev\"]");
        assertFalse(r.allows(Collections.singletonList("home"), ""));
        // Takma adla yazilsa da asil adi listede
        assertFalse(r.allows(Arrays.asList("ehome", "home", "homes"), "ev1"));
        assertTrue(r.allows(Collections.singletonList("msg"), "Ali home"));
        assertFalse(r.allows(Arrays.asList("clan", "klan"), "EV"));
        assertFalse(r.allows(Collections.singletonList("klan"), " ev  2"));
        assertTrue(r.allows(Collections.singletonList("klan"), "evet"));
        assertTrue(r.allows(Collections.singletonList("klan"), ""));
    }

    @Test
    public void allowedCommands() throws Exception {
        FightRules r = rules("komut-modu: izin\nizinli-komutlar: [msg, \"klan sohbet\"]");
        assertTrue(r.allows(Collections.singletonList("msg"), "Ali selam"));
        assertTrue(r.allows(Collections.singletonList("klan"), "sohbet"));
        assertFalse(r.allows(Collections.singletonList("klan"), "ev"));
        assertFalse(r.allows(Collections.singletonList("home"), ""));
    }

    @Test
    public void mistakesAreTold() throws Exception {
        FightRules r = rules("sure: 0\ngosterge: ortada\nkomut-modu: hepsi\ntekrar-suresi: abc\ntekrar:\n  uc: [a]\n  3: \"say {oyuncu}\"\n  5: [b, c]");
        assertEquals(said.toString(), 5, said.size());
        assertEquals(15_000, r.span);
        assertTrue(r.blacklist);
        assertEquals(Collections.singletonList("say {oyuncu}"), r.repeats.get(3));
        assertEquals(Arrays.asList("b", "c"), r.repeats.get(5));
        assertEquals(FightRules.Show.CUBUK, rules("gosterge: Çubuk").show);
        assertEquals(FightRules.Show.YOK, rules("gosterge: yok").show);
    }
}
