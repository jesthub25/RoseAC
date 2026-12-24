package org.jestron.roseac.server;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class StaffChatTest {

    /** Isaretle ya da acik modda yazilan oraya gider; baska hicbir ileti kaybolmaz. */
    @Test
    public void picksOnlyStaffMessages() {
        assertEquals("gel", StaffChat.pick("#", false, "#gel"));
        assertEquals("gel", StaffChat.pick("#", false, "#  gel "));
        assertNull(StaffChat.pick("#", false, "merhaba #1"));
        assertNull(StaffChat.pick("#", false, "#"));
        assertNull(StaffChat.pick("", false, "#gel"));
        assertEquals("merhaba", StaffChat.pick("#", true, "merhaba"));
        // Acik modda bos isaret de herkese gitmez
        assertEquals("#", StaffChat.pick("#", true, "#"));
        assertEquals("gel", StaffChat.pick("#", true, "#gel"));
    }

    @Test
    public void mentionsWholeNames() {
        assertTrue(StaffChat.mentions("ahmet bi baksana", "Ahmet"));
        assertTrue(StaffChat.mentions("bak, Ahmet!", "Ahmet"));
        assertFalse(StaffChat.mentions("Ahmet_1 geldi", "Ahmet"));
        assertFalse(StaffChat.mentions("mAhmet", "Ahmet"));
    }

    @Test
    public void cleansColours() {
        assertEquals("a b", StaffChat.clean("\u00a7ca\nb"));
        assertEquals(256, StaffChat.clean(new String(new char[400]).replace('\0', 'x')).length());
    }
}
