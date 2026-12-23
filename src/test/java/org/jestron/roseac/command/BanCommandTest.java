package org.jestron.roseac.command;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BanCommandTest {

    private static final long DAY = 86_400_000L;

    private static String terms(String line) {
        BanCommand.Terms t = BanCommand.terms(line.split(" "), 1, 777);
        return t.ms + "|" + t.reason;
    }

    @Test
    public void durationAndReason() {
        assertEquals(7 * DAY + "|Hile yaptı", terms("Ali 7d Hile yaptı"));
        assertEquals(3 * DAY + "|Hile", terms("Ali 3 gün Hile"));
        assertEquals("0|Hile", terms("Ali 0 Hile"));
        assertEquals("0|", terms("Ali süresiz"));
        assertEquals("777|Hile yapıyor", terms("Ali Hile yapıyor"));
        assertEquals("777|", terms("Ali"));
        assertEquals(DAY + DAY / 2 + "|x", terms("Ali 1d12h x"));
    }

    /** Yanlis yazilan sure sebep sanilip suresiz yasaga donusmez. */
    @Test
    public void unclearDurationIsRefused() {
        assertEquals(-1, BanCommand.terms("Ali 7x Hile".split(" "), 1, 0).ms);
        assertEquals(-1, BanCommand.terms("Ali 7 Hile".split(" "), 1, 0).ms);
        assertEquals(-1, BanCommand.terms("Ali 30".split(" "), 1, 0).ms);
    }
}
