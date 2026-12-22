package org.jestron.roseac.server;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.logging.Logger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StateTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void remembersAcrossRestarts() {
        File f = new File(folder.getRoot(), "durum.yml");
        State s = new State(f, Logger.getAnonymousLogger());
        s.set("panel.900000000000000009", "123");
        s.set("bakim.acik", true);
        s.set("raporlar", Arrays.asList("1|2|ACIK|a|b|c||||d|e: 'f' #g"));
        s.save();
        State again = new State(f, Logger.getAnonymousLogger());
        assertEquals("123", again.text("panel.900000000000000009"));
        assertTrue(again.flag("bakim.acik"));
        assertEquals("1|2|ACIK|a|b|c||||d|e: 'f' #g", again.list("raporlar").get(0));
        assertEquals("", again.text("yok"));
    }

    @Test
    public void countdownText() {
        assertEquals("5 dakika", Countdown.time(300));
        assertEquals("1 dk 30 sn", Countdown.time(90));
        assertEquals("30 saniye", Countdown.time(30));
    }
}
