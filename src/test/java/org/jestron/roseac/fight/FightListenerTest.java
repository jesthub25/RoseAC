package org.jestron.roseac.fight;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FightListenerTest {

    @Test
    public void selfInflictedKicks() {
        assertTrue(FightListener.own("TIMEOUT", ""));
        assertTrue(FightListener.own("DUPLICATE_LOGIN", ""));
        assertFalse(FightListener.own("PLUGIN", "Invalid"));
        assertFalse(FightListener.own("KICK_COMMAND", "timed out"));
        // Nedeni soylemeyen sunucu: metinden
        assertTrue(FightListener.own("", "Timed out"));
        assertTrue(FightListener.own("UNKNOWN", "disconnect.spam"));
        assertTrue(FightListener.own("", "Illegal characters in chat"));
        assertFalse(FightListener.own("", "Küfür"));
        assertFalse(FightListener.own("", null));
    }

    @Test
    public void countdownNeverShowsZeroEarly() {
        assertEquals(15, Fights.seconds(15_000));
        assertEquals(15, Fights.seconds(14_001));
        assertEquals(1, Fights.seconds(1));
        assertEquals(0, Fights.seconds(0));
        assertEquals(0, Fights.seconds(-500));
    }
}
