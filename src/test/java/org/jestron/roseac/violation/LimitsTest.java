package org.jestron.roseac.violation;

import org.jestron.roseac.config.LimitRules;
import org.jestron.roseac.config.LimitRules.Kind;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

public class LimitsTest {

    private static final long HOUR = 3_600_000L;

    @Test
    public void window() throws Exception {
        java.lang.reflect.Method m = LimitRules.class.getDeclaredMethod("rule", String.class);
        m.setAccessible(true);
        LimitRules.Rule two = (LimitRules.Rule) m.invoke(null, "2/1h"), none = (LimitRules.Rule) m.invoke(null, "0/1h");
        long now = 100 * HOUR;
        assertNull(Limits.until(Collections.<Long>emptyList(), two, now));
        assertNull(Limits.until(Arrays.asList(now - 5 * HOUR, now - 1000), two, now));
        // Ikinci en yeni kayit dusunce yer acilir
        assertEquals(Long.valueOf(now - 1800_000L + HOUR), Limits.until(Arrays.asList(now - 1800_000L, now - 1000), two, now));
        assertEquals(Long.valueOf(now - 2000 + HOUR), Limits.until(Arrays.asList(now - 1800_000L, now - 2000, now - 1000), two, now));
        assertEquals(Long.valueOf(Long.MAX_VALUE), Limits.until(Collections.<Long>emptyList(), none, now));
    }

    @Test
    public void survivesRestart() {
        Limits.Use u = Limits.Use.of(new Limits.Use(Kind.AF, 5, "d123", "a|b", "Ad | Soyad").line());
        assertEquals(Kind.AF, u.kind);
        assertEquals("ab", u.target);
        assertEquals("Ad | Soyad", u.name);
        assertNull(Limits.Use.of("bozuk"));
        assertNull(Limits.Use.of("yok|1|a|b|c"));
        assertNull(Limits.Use.of("ban|x|a|b|c"));
    }
}
