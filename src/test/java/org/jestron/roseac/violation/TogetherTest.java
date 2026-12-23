package org.jestron.roseac.violation;

import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.config.Checks;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TogetherTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Checks checks;

    @Before
    public void load() throws Exception {
        checks = Checks.load(folder.getRoot(), n -> TogetherTest.class.getResourceAsStream("/" + n), "orta");
    }

    private double[] vl(Object... pairs) {
        double[] out = new double[CheckType.ALL.length];
        for (int i = 0; i < pairs.length; i += 2) {
            CheckType t = (CheckType) pairs[i];
            out[t.ordinal()] = checks.get(t).punishAt * ((Number) pairs[i + 1]).doubleValue();
        }
        return out;
    }

    @Test
    public void severalCombatChecksTogether() {
        assertTrue(checks.together);
        assertNull("iki kontrol yetmez", Together.combat(vl(CheckType.REACH_A, 0.9, CheckType.HITBOX_A, 0.9), checks));
        assertNull("az birikim yetmez", Together.combat(vl(CheckType.REACH_A, 0.3, CheckType.HITBOX_A, 0.3, CheckType.KILLAURA_B, 0.3), checks));
        assertNull("tek tuk isaretler", Together.combat(vl(CheckType.REACH_A, 0.9, CheckType.HITBOX_A, 0.1, CheckType.KILLAURA_B, 0.1, CheckType.KILLAURA_C, 0.1), checks));
        assertNull("hareket kontrolleri sayilmaz", Together.combat(vl(CheckType.FLY_A, 0.9, CheckType.SPEED_A, 0.9, CheckType.STRAFE_A, 0.9), checks));
        assertNull("ceza vermeyenler sayilmaz", Together.combat(vl(CheckType.AIM_A, 2, CheckType.AIM_C, 2, CheckType.AUTOCLICKER_B, 2), checks));
        assertEquals("birlikte: Reach A %50 Hitbox A %50 KillAura B %30", Together.combat(vl(CheckType.REACH_A, 0.5, CheckType.HITBOX_A, 0.5, CheckType.KILLAURA_B, 0.3), checks));
    }

    @Test
    public void signsAreCollected() {
        double[] v = new double[CheckType.ALL.length];
        v[CheckType.AIM_C.ordinal()] = checks.get(CheckType.AIM_C).alertAt;
        v[CheckType.AUTOCLICKER_B.ordinal()] = checks.get(CheckType.AUTOCLICKER_B).alertAt;
        v[CheckType.FLY_A.ordinal()] = 20;
        assertTrue(Together.signs(v, checks).isEmpty());
        v[CheckType.TRIGGERBOT_A.ordinal()] = 1;
        assertEquals("[Aim C, AutoClicker B, TriggerBot A]", Together.signs(v, checks).toString());
    }

    @Test
    public void easyLevelWaitsForEachCheck() throws Exception {
        assertFalse(Checks.load(folder.getRoot(), n -> TogetherTest.class.getResourceAsStream("/" + n), "basit").together);
    }
}
