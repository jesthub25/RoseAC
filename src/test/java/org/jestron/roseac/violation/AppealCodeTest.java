package org.jestron.roseac.violation;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class AppealCodeTest {

    private static final byte[] KEY = "anahtar".getBytes(StandardCharsets.US_ASCII);

    private static Ban ban(String name, long time) {
        return new Ban(null, name, "", "Hile", "Y", "Oyun", time, 0);
    }

    @Test
    public void staysTheSameForTheBan() {
        Ban b = ban("Ali", 1000);
        String code = Appeals.code(KEY, b);
        assertTrue(code, code.matches("[A-HJ-KMNP-Z2-9]{7}"));
        b.id = 5;
        b.uuid = "sonradan-ogrenildi";
        b.name = "ALI";
        assertEquals("numara, kimlik ve harf boyu kodu degistirmez", code, Appeals.code(KEY, b));
        assertNotEquals(code, Appeals.code("baska".getBytes(StandardCharsets.US_ASCII), ban("Ali", 1000)));
    }

    @Test
    public void differsBetweenBans() {
        Set<String> all = new HashSet<>();
        for (int i = 0; i < 20000; i++) {
            all.add(Appeals.code(KEY, ban("Oyuncu" + i % 100, i)));
        }
        assertEquals(20000, all.size());
    }
}
