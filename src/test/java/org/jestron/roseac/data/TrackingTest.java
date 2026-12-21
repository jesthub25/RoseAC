package org.jestron.roseac.data;

import org.jestron.roseac.world.Box;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TrackingTest {

    @Test
    public void laggedKeepsOldValueUntilAcknowledged() {
        Lagged l = new Lagged(0.1);
        l.set(0.1, 5);
        l.set(0.2, 10);
        assertEquals(0.2, l.now(), 0);
        assertEquals(0.1, l.min(), 0);
        l.prune(13);
        assertEquals(0.1, l.min(), 0);
        l.prune(14);
        assertEquals(0.2, l.min(), 0);
        assertTrue(l.steady());
    }

    @Test
    public void trackedCoversInterpolation() {
        Tracked t = new Tracked();
        assertNull(t.possible(0, 0, false));
        t.relative(1, 0, 0, 1);
        assertNull("ilk konum bilinmeden izlenmez", t.possible(9, 0, false));
        t.absolute(0, 64, 0, 1);
        t.advance(2, 10, false);
        assertTrue(t.possible(2, 11, false).contains(0, 64, 0));
        t.relative(3, 0, 0, 4);
        Box before = t.possible(3, 13, false);
        assertFalse("onaylanmadan yeni konum sayilmaz", before.contains(3, 64, 0));
        Box maybe = t.possible(4, 13, false);
        assertTrue("uygulanmis olabilir", maybe.contains(3, 64, 0) && maybe.contains(0, 64, 0));
        t.advance(5, 14, false);
        Box moving = t.possible(5, 14, false);
        assertTrue(moving.contains(0, 64, 0));
        assertTrue(moving.contains(1, 64, 0));
        assertFalse(moving.contains(3, 64, 0));
        Box done = t.possible(5, 19, false);
        assertTrue(done.contains(3, 64, 0));
        assertFalse(done.contains(1, 64, 0));
    }
}
