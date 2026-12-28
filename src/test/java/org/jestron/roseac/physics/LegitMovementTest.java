package org.jestron.roseac.physics;

import org.jestron.roseac.world.ShapeTable;
import org.junit.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Bagimsiz bir fizik simulatorunun urettigi yasal hareketlerde hic sapma olmamali. */
public class LegitMovementTest {

    static Replay load(String name) throws Exception {
        ShapeTable t = ShapeTable.load(LegitMovementTest.class.getResourceAsStream("/carpisma-1.16.txt"));
        return Replay.read(new InputStreamReader(new GZIPInputStream(LegitMovementTest.class.getResourceAsStream("/iz-" + name + ".txt.gz")),
                StandardCharsets.UTF_8), t);
    }

    @Test
    public void legitMovementHasNoOffset() throws Exception {
        // Milyonlarca tik icinden secilen en zor anlar: basamakta ziplama, iksirler, geri tepme, bal ve slime
        for (String s : new String[]{"basamak-yeni", "merdiven-yeni", "bal-yeni", "iksir-eski", "akinti-eski", "itme-eski"}) {
            Replay r = load(s);
            r.run(s.endsWith("eski"), null);
            assertEquals(s + " sapma", 0, r.maxOff, 0.005);
            assertEquals(s + " sahte yer", 0, r.spoof);
        }
        for (String s : new String[]{"parkour-yeni", "ice-yeni", "special-yeni", "web-yeni", "water-yeni", "ladder-yeni", "cliff-yeni", "parkour-eski"}) {
            Replay r = load(s);
            r.run(s.endsWith("eski"), null);
            assertTrue(s, r.moves > 200);
            assertEquals(s + " sapma", 0, r.maxOff, 0.005);
            assertEquals(s + " sahte yer", 0, r.spoof);
            assertEquals(s + " duvar", 0, r.phase);
        }
    }
}
