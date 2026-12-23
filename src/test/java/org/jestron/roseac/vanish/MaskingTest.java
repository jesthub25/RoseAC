package org.jestron.roseac.vanish;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MaskingTest {

    private final Set<String> commands = new HashSet<>(Arrays.asList("msg", "tell", "tpa"));

    private String mask(String line) {
        return Masking.mask(line, commands, n -> n.equalsIgnoreCase("Gizli") || n.equals("OnAltiHarfliAd16"));
    }

    @Test
    public void hiddenNamesLookOffline() {
        assertEquals("/msg Gizli. selam Gizli", mask("/msg Gizli selam Gizli"));
        assertEquals("/minecraft:tell gizli. hey", mask("/minecraft:tell gizli hey"));
        assertEquals("/TPA GIZLI.", mask("/TPA GIZLI"));
        assertEquals("/msg OnAltiHarfliAd1. x", mask("/msg OnAltiHarfliAd16 x"));
        assertEquals("/msg  Gizli. x", mask("/msg  Gizli x"));
    }

    @Test
    public void othersAreUntouched() {
        assertNull(mask("/msg Ali Gizli nerede"));
        assertNull(mask("/msg"));
        assertNull(mask("/home Gizli"));
        assertNull(mask("/"));
        assertEquals("msg", Masking.label("/essentials:MSG a"));
        assertEquals("", Masking.target("/msg"));
    }
}
