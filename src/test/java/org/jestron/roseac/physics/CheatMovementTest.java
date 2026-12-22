package org.jestron.roseac.physics;

import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Traits;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Duz zeminde temel hileler ve geri tepme. */
public class CheatMovementTest {

    private final Replay.MapWorld world = new Replay.MapWorld();
    private final MovementEngine engine = new MovementEngine();
    private final MoveState s = new MoveState();
    private final MoveInput in = new MoveInput();
    private final List<Knock> knocks = new ArrayList<>();

    @Before
    public void floor() {
        BlockInfo stone = new BlockInfo(Traits.STONE, BlockInfo.CUBE, 0, false);
        for (int x = -40; x <= 40; x++) {
            for (int z = -40; z <= 40; z++) {
                world.blocks.put(Replay.MapWorld.key(x, 63, z), stone);
            }
        }
        s.teleport(0.5, 64, 0.5);
        for (int i = 0; i < 4; i++) {
            step(0, 0, 0, false);
        }
    }

    private MoveResult step(double dx, double dy, double dz, boolean sprint) {
        in.reset();
        in.jumps.add((double) 0.42f);
        in.sprintMaybe = sprint;
        in.walkMaybe = !sprint;
        return engine.move(s, in, world, s.x + dx, s.y + dy, s.z + dz, knocks);
    }

    @Test
    public void standingIsClean() {
        MoveResult r = step(0, 0, 0, false);
        assertEquals(0, r.total(), 1.0E-6);
        assertTrue(r.wasGround);
        assertTrue(r.groundPossible);
    }

    /** 1.16 istemcisi 0'in altindaki zemini gormez, onun hareketi yargilanmaz; yeni istemci icin degisen bir sey yok. */
    @Test
    public void oldClientBelowZeroIsNotJudged() {
        world.blocks.put(Replay.MapWorld.key(0, -20, 0), new BlockInfo(Traits.STONE, BlockInfo.CUBE, 0, false));
        for (int protocol : new int[]{754, 774}) {
            s.teleport(0.5, -19, 0.5);
            in.reset();
            in.protocol = protocol;
            in.walkMaybe = true;
            MoveResult r = engine.move(s, in, world, 0.5, -19, 0.5, knocks);
            assertEquals(protocol == 754, r.skipped);
        }
        // 0'in ustunde eski istemci de denetlenir
        s.teleport(0.5, 64, 0.5);
        in.reset();
        in.protocol = 754;
        assertFalse(engine.move(s, in, world, 0.5, 64, 0.5, knocks).skipped);
    }

    @Test
    public void sprintJumpIsClean() {
        // yaw 0: ileri = +z
        double vz = 0;
        for (int i = 0; i < 10; i++) {
            double d = vz + 0.13 * 0.98;
            assertEquals(0, step(0, 0, d, true).total(), 1.0E-4);
            vz = d * 0.546;
        }
        double z = vz + 0.2 + 0.13 * 0.98, y = 0.42f;
        MoveResult r = step(0, y, z, true);
        assertEquals(0, r.total(), 1.0E-4);
        assertTrue(r.jumped);
        for (int i = 0; i < 5; i++) {
            y = (y - 0.08) * 0.98;
            z = z * (i == 0 ? 0.546 : 0.91) + 0.026 * 0.98;
            assertEquals(0, step(0, y, z, true).total(), 1.0E-4);
        }
    }

    /** Patlama: ustteki blok istemcide belirsizken gelen itme, yuvarlanmis hizla uygulanir ve suzulme surer. */
    @Test
    public void knockUnderUncertainCeilingIsClean() {
        knockNearUncertain(-3.0E-5, 66);
    }

    /** 1.21.9+: hiz paketi yuvarlanir. Kirinti kadar fazla yukselme, belirsiz blok yanindayken basamak sayilmamali. */
    @Test
    public void roundedKnockIsNotAStep() {
        knockNearUncertain(3.0E-5, 63);
    }

    private void knockNearUncertain(double error, int height) {
        Knock k = new Knock(-0.288, 0.2403, -0.1445, true, 0, 1, true);
        k.possible = true;
        knocks.add(k);
        double y = 0.2403 + error, x = -0.288, z = -0.1445;
        for (int i = 0; i < 4; i++) {
            in.reset();
            in.jumps.add((double) 0.42f);
            in.walkMaybe = true;
            for (int b = 0; b < 4 && i == 0; b++) {
                // Belirsizlik yalnizca ilk tikte: sonrasinda beklenen hiz dogru olmali
                in.uncertain.add(new long[]{-(b & 1), height, -(b >> 1)});
            }
            MoveResult r = engine.move(s, in, world, s.x + x, s.y + y, s.z + z, knocks);
            assertEquals("tik " + i, 0, r.total(), 1.0E-3);
            knocks.clear();
            y = (y - 0.08) * 0.98;
            x *= i == 0 ? 0.546 : 0.91;
            z *= i == 0 ? 0.546 : 0.91;
        }
    }

    @Test
    public void hoverIsDetected() {
        step(0, 0.42f, 0, false);
        double sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += step(0, 0, 0, false).total();
        }
        assertTrue("toplam=" + sum, sum > 0.8);
    }

    @Test
    public void speedIsDetected() {
        double sum = 0;
        for (int i = 0; i < 20; i++) {
            sum += step(0, 0, 0.36, true).total();
        }
        assertTrue("toplam=" + sum, sum > 0.8);
    }

    @Test
    public void stepAndHighJumpAreDetected() {
        assertTrue(step(0, 1, 0.1, true).total() > 0.3);
        s.teleport(0.5, 64, 0.5);
        step(0, 0, 0, false);
        step(0, 0, 0, false);
        assertTrue(step(0, 0.8, 0, false).total() > 0.3);
    }

    @Test
    public void groundSpoofIsImpossible() {
        double y = 0.42f;
        MoveResult r = null;
        for (int i = 0; i < 4; i++) {
            r = step(0, y, 0, false);
            y = (y - 0.08) * 0.98;
        }
        assertFalse(r.groundPossible);
    }

    private Knock knock() {
        Knock k = new Knock(0.4, 0.36, 0, true, 1, 2, true);
        k.possible = true;
        k.certain = true;
        knocks.add(k);
        return k;
    }

    @Test
    public void takenKnockbackIsClean() {
        Knock k = knock();
        MoveResult r = step(0.4, 0.36, 0, false);
        assertEquals(0, r.total(), 1.0E-4);
        assertEquals(1, r.knocksUsed);
        assertEquals(0, k.best, 1.0E-4);
    }

    @Test
    public void ignoredKnockbackIsMeasured() {
        Knock k = knock();
        MoveResult r = step(0, 0, 0, false);
        assertEquals(0, r.total(), 1.0E-4);
        assertTrue("sapma=" + k.best, k.best > 0.3);
    }

    @Test
    public void noSlowIsMeasured() {
        double sum = 0, vz = 0;
        for (int i = 0; i < 15; i++) {
            double d = vz + 0.1 * 0.98;
            in.reset();
            in.jumps.add((double) 0.42f);
            in.useSure = true;
            MoveResult r = engine.move(s, in, world, s.x, s.y, s.z + d, knocks);
            assertEquals(0, r.total(), 1.0E-3);
            sum += r.slowH;
            vz = d * 0.546;
        }
        assertTrue("toplam=" + sum, sum > 0.6);
    }
}
