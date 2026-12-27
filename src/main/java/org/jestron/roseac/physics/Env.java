package org.jestron.roseac.physics;

import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Box;
import org.jestron.roseac.world.Traits;
import org.jestron.roseac.world.WorldView;

import java.util.Arrays;
import java.util.List;

/** Hareketin gectigi bolgedeki bloklarin tek taramada cikarilan ozeti. */
final class Env {

    /** x1,y1,z1,x2,y2,z2 alti alti. */
    double[] box = new double[6 * 64];
    boolean[] sure = new boolean[64];
    int boxes;

    boolean loaded;
    /** Yakinda istemcinin tanimadigi, hareket kuralini degistiren bir blok var: kiyaslanamaz. */
    boolean alien;
    boolean dynamic;
    boolean climbSure;
    boolean climbMaybe;
    boolean climbEnd;
    boolean stuckSure;
    boolean stuckMaybe;
    double stuckH;
    double stuckV;
    boolean web;
    boolean slime;
    boolean bed;
    boolean honey;
    boolean bubble;
    boolean powder;
    /** Baslangictaki sivi derinligi (ayaktan yuzeye); temas yoksa negatif. */
    double water;
    double lava;
    /** Ayni derinlik, ama ayak izi daraltilarak: kesin temas. */
    double waterSure;
    double lavaSure;
    double waterEnd;
    double lavaEnd;
    boolean waterNear;
    boolean lavaNear;
    final double[] friction = new double[8];
    int frictions;
    boolean slowFloor;
    boolean honeyFloor;

    private void addBox(double x1, double y1, double z1, double x2, double y2, double z2, boolean s) {
        if (boxes == sure.length) {
            box = Arrays.copyOf(box, box.length * 2);
            sure = Arrays.copyOf(sure, sure.length * 2);
        }
        int i = boxes * 6;
        box[i] = x1;
        box[i + 1] = y1;
        box[i + 2] = z1;
        box[i + 3] = x2;
        box[i + 4] = y2;
        box[i + 5] = z2;
        sure[boxes++] = s;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static boolean isUncertain(List<long[]> list, int x, int y, int z) {
        for (int i = 0; i < list.size(); i++) {
            long[] p = list.get(i);
            if (p[0] == x && p[1] == y && p[2] == z) {
                return true;
            }
        }
        return false;
    }

    void scan(WorldView w, MoveInput in, double x0, double y0, double z0, double x1, double y1, double z1) {
        boxes = 0;
        alien = false;
        boolean flat = in.protocol < 393;
        dynamic = climbSure = climbMaybe = climbEnd = stuckSure = stuckMaybe = web = slime = bed = honey = false;
        bubble = powder = waterNear = lavaNear = slowFloor = honeyFloor = false;
        stuckH = stuckV = 1;
        water = lava = waterEnd = lavaEnd = waterSure = lavaSure = -1;
        frictions = 0;
        double hw = in.halfWidth;
        double pad = 0.4;
        int bx1 = floor(Math.min(x0, x1) - hw - pad), bx2 = floor(Math.max(x0, x1) + hw + pad);
        int bz1 = floor(Math.min(z0, z1) - hw - pad), bz2 = floor(Math.max(z0, z1) + hw + pad);
        int by1 = floor(Math.min(y0, y1) - 0.75) - 1, by2 = floor(Math.max(y0, y1) + in.tallHeight + 0.6);
        loaded = w.loaded(bx1, bz1) && w.loaded(bx2, bz2) && w.loaded(bx1, bz2) && w.loaded(bx2, bz1);
        if (!loaded || (long) (bx2 - bx1 + 1) * (bz2 - bz1 + 1) * (by2 - by1 + 1) > 4000) {
            loaded = false;
            return;
        }
        int fx = floor(x0), fy = floor(y0), fz = floor(z0);
        int ex = floor(x1), ey = floor(y1), ez = floor(z1);
        int under = floor(y0 - 0.5000001);
        double centerFriction = 0.6;
        for (int bx = bx1; bx <= bx2; bx++) {
            for (int bz = bz1; bz <= bz2; bz++) {
                boolean inStart = bx + 1 > x0 - hw + 0.001 && bx < x0 + hw - 0.001 && bz + 1 > z0 - hw + 0.001 && bz < z0 + hw - 0.001;
                boolean inEnd = bx + 1 > x1 - hw + 0.001 && bx < x1 + hw - 0.001 && bz + 1 > z1 - hw + 0.001 && bz < z1 + hw - 0.001;
                boolean nearStart = bx + 1 > x0 - hw - 0.05 && bx < x0 + hw + 0.05 && bz + 1 > z0 - hw - 0.05 && bz < z0 + hw + 0.05;
                BlockInfo above = null;
                for (int by = by2; by >= by1; by--) {
                    BlockInfo b = w.at(bx, by, bz);
                    boolean unc = !in.uncertain.isEmpty() && isUncertain(in.uncertain, bx, by, bz);
                    if (unc) {
                        // Istemci bu blogu dolu veya bos goruyor olabilir.
                        dynamic = true;
                        addBox(bx, by, bz, bx + 1, by + 1, bz + 1, false);
                    }
                    if (b == BlockInfo.AIR) {
                        above = b;
                        if (by == under && inStart) {
                            addFriction(0.6);
                        }
                        continue;
                    }
                    Traits t = b.traits;
                    if (in.protocol < 755 && (by > 255 || by < 0 && Math.min(y0, y1) < by + 1.6)) {
                        // 1.16 ve alti istemci 0-255 disindaki bloklari hic gormez
                        alien = true;
                    }
                    if (in.protocol < t.since || flat) {
                        if (in.protocol < t.since && t.is(Traits.PHYSICS) || flat && (b.fluid > 0 && !t.is(Traits.WATER | Traits.LAVA) || t.is(Traits.BUBBLE))) {
                            alien = true;
                        }
                        if (b.solid() && !b.cube) {
                            // Istemci bu blogu baska sekilde goruyor olabilir: hem kendi kutulari hem tam kup ihtimal dahilinde.
                            unc = true;
                            dynamic = true;
                            addBox(bx, by, bz, bx + 1, by + 1, bz + 1, false);
                        }
                    }
                    boolean dyn = t.is(Traits.DYNAMIC);
                    if (dyn) {
                        dynamic = true;
                        if (!b.solid() || t.is(Traits.SCAFFOLD | Traits.POWDER)) {
                            addBox(bx, by, bz, bx + 1, by + 1, bz + 1, false);
                        }
                    }
                    for (Box s : b.boxes) {
                        addBox(bx + s.x1, by + s.y1, bz + s.z1, bx + s.x2, by + s.y2, bz + s.z2, !dyn && !unc);
                    }
                    if (b.fluid > 0) {
                        double top = by + (above != null && above.fluid > 0 && above.lava == b.lava ? 1 : b.fluid);
                        double ds = nearStart && by < y0 + in.tallHeight ? top - y0 : -1;
                        boolean core = inStart && bx + 1 > x0 - hw + 0.03 && bx < x0 + hw - 0.03 && bz + 1 > z0 - hw + 0.03 && bz < z0 + hw - 0.03 && !unc;
                        double de = inEnd && by < y1 + in.tallHeight ? top - y1 : -1;
                        if (b.lava) {
                            lavaNear = true;
                            lava = Math.max(lava, ds);
                            lavaSure = core ? Math.max(lavaSure, ds) : lavaSure;
                            lavaEnd = Math.max(lavaEnd, de);
                        } else {
                            waterNear = true;
                            water = Math.max(water, ds);
                            waterSure = core ? Math.max(waterSure, ds) : waterSure;
                            waterEnd = Math.max(waterEnd, de);
                        }
                        if (t.is(Traits.BUBBLE)) {
                            bubble = true;
                        }
                    }
                    if (t.flags != 0) {
                        boolean climb = t.is(Traits.CLIMB) || t.is(Traits.TRAPDOOR) && b.open && w.at(bx, by - 1, bz).traits.is(Traits.LADDER);
                        if (climb || t.is(Traits.POWDER)) {
                            if (bx == fx && by == fy && bz == fz && !unc) {
                                climbSure = climb;
                            }
                            if (nearStart && by <= y0 + 0.1 && by + 1 >= y0 - 0.1) {
                                climbMaybe = true;
                            }
                            if (inEnd && by <= y1 + 0.1 && by + 1 >= y1 - 0.1 || bx == ex && by == ey && bz == ez) {
                                climbEnd = true;
                            }
                        }
                        if (t.is(Traits.STUCK) && by < y0 + in.tallHeight + 0.02 && by + 1 > y0 - 0.02) {
                            if (nearStart) {
                                boolean weave = in.weaving && t.is(Traits.COBWEB);
                                stuckH = stuckMaybe ? Math.max(stuckH, weave ? 0.5 : t.stuckH) : weave ? 0.5 : t.stuckH;
                                stuckV = stuckMaybe ? Math.max(stuckV, weave ? 0.25 : t.stuckV) : weave ? 0.25 : t.stuckV;
                                stuckMaybe = true;
                            }
                            double q = in.coarse ? 0.07 : 0.02;
                            if (bx + 1 > x0 - hw + q && bx < x0 + hw - q && bz + 1 > z0 - hw + q && bz < z0 + hw - q
                                    && by < y0 + in.lowHeight - q && by + 1 > y0 + q && !unc && !t.is(Traits.POWDER)) {
                                stuckSure = true;
                            }
                        }
                        web |= t.is(Traits.STUCK);
                        powder |= t.is(Traits.POWDER);
                        honey |= t.is(Traits.HONEY);
                        if (by <= y0 + 0.01) {
                            slime |= t.is(Traits.SLIME);
                            bed |= t.is(Traits.BED);
                        }
                    }
                    if (by == under && inStart) {
                        addFriction(t.friction);
                        if (flat && t.friction == 0.989) {
                            addFriction(0.98);
                        }
                        if (bx == fx && bz == fz) {
                            centerFriction = t.friction;
                        }
                    }
                    if (t.speedFactor != 1 && by >= y1 - 1.51 && by <= y1 + 0.01) {
                        slowFloor = true;
                    }
                    if (t.jumpFactor != 1 && by >= y0 - 1.51 && by <= y0 + 0.01) {
                        honeyFloor = true;
                    }
                    above = b;
                }
            }
        }
        if (frictions == 0) {
            addFriction(centerFriction);
        }
        addFriction(centerFriction);
    }

    private void addFriction(double f) {
        for (int i = 0; i < frictions; i++) {
            if (friction[i] == f) {
                return;
            }
        }
        if (frictions < friction.length) {
            friction[frictions++] = f;
        }
    }

    /** Ayaktan asagi en yakin zemine uzaklik. e: ayak izinin ne kadar genis (+) ya da dar (-) alinacagi. */
    double floorBelow(double x, double y, double z, double hw, double e, boolean onlySure) {
        double best = 100;
        double w = hw + e;
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (onlySure && !sure[i]) {
                continue;
            }
            if (box[k] < x + w && box[k + 3] > x - w && box[k + 2] < z + w && box[k + 5] > z - w) {
                double gap = y - box[k + 4];
                if (gap >= -1.0E-5 && gap < best) {
                    best = Math.max(0, gap);
                }
            }
        }
        return best;
    }

    double ceilingAbove(double x, double top, double z, double hw, double e, boolean onlySure) {
        double best = 100;
        double w = hw + e;
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (onlySure && !sure[i]) {
                continue;
            }
            if (box[k] < x + w && box[k + 3] > x - w && box[k + 2] < z + w && box[k + 5] > z - w) {
                double gap = box[k + 1] - top;
                if (gap >= -1.0E-5 && gap < best) {
                    best = Math.max(0, gap);
                }
            }
        }
        return best;
    }

    /** Verilen yukseklikte (alt..ust toleransla) bir zemin yuzeyi var mi. */
    boolean topAt(double x1, double z1, double x2, double z2, double hw, double e, double low, double high) {
        double minX = Math.min(x1, x2) - hw - e, maxX = Math.max(x1, x2) + hw + e;
        double minZ = Math.min(z1, z2) - hw - e, maxZ = Math.max(z1, z2) + hw + e;
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (box[k] < maxX && box[k + 3] > minX && box[k + 2] < maxZ && box[k + 5] > minZ) {
                double top = box[k + 4];
                if (top >= low && top <= high || !sure[i] && high >= box[k + 1] && low <= top + 0.5) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Govdeye yandan bitisik engel: 1=+x, 2=-x, 4=+z, 8=-z. */
    int walls(double x, double y, double z, double hw, double height, double reach) {
        int out = 0;
        double y1 = y + 0.01, y2 = y + height - 0.01;
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (box[k + 1] >= y2 || box[k + 4] <= y1) {
                continue;
            }
            boolean ox = box[k] < x + hw && box[k + 3] > x - hw;
            boolean oz = box[k + 2] < z + hw && box[k + 5] > z - hw;
            if (oz && box[k] < x + hw + reach && box[k + 3] > x + hw - 0.02) {
                out |= 1;
            }
            if (oz && box[k + 3] > x - hw - reach && box[k] < x - hw + 0.02) {
                out |= 2;
            }
            if (ox && box[k + 2] < z + hw + reach && box[k + 5] > z + hw - 0.02) {
                out |= 4;
            }
            if (ox && box[k + 5] > z - hw - reach && box[k + 2] < z - hw + 0.02) {
                out |= 8;
            }
        }
        return out;
    }

    boolean near(double x, double y, double z, double hw, double height) {
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (box[k] < x + hw && box[k + 3] > x - hw && box[k + 2] < z + hw && box[k + 5] > z - hw
                    && box[k + 1] < y + height && box[k + 4] > y - 0.3) {
                return true;
            }
        }
        return false;
    }

    boolean edgeNear(double x, double y, double z, double hw, double step) {
        return floorBelow(x + 0.25, y, z, hw, 0, false) > step || floorBelow(x - 0.25, y, z, hw, 0, false) > step
                || floorBelow(x, y, z + 0.25, hw, 0, false) > step || floorBelow(x, y, z - 0.25, hw, 0, false) > step
                || floorBelow(x + 0.2, y, z + 0.2, hw, 0, false) > step || floorBelow(x - 0.2, y, z - 0.2, hw, 0, false) > step
                || floorBelow(x + 0.2, y, z - 0.2, hw, 0, false) > step || floorBelow(x - 0.2, y, z + 0.2, hw, 0, false) > step;
    }

    /** Ustunde durulan kesin bir kutunun icine inildi mi: baslangicta da bitiste de ayagin altinda, ust yuzu simdi ayagin ustunde. */
    boolean sunk(double x0, double y0, double z0, double x1, double y1, double z1, double hw) {
        double w = hw - 0.05;
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (sure[i] && box[k + 4] > y1 + 0.05 && box[k + 4] <= y0 + 0.25 && box[k + 1] < y1 + 1
                    && box[k] < x1 + w && box[k + 3] > x1 - w && box[k + 2] < z1 + w && box[k + 5] > z1 - w
                    && box[k] < x0 + w && box[k + 3] > x0 - w && box[k + 2] < z0 + w && box[k + 5] > z0 - w) {
                return true;
            }
        }
        return false;
    }

    /** Baslangicta temas edilmeyen kesin bir kutunun icine girildi mi. */
    boolean entered(double x0, double y0, double z0, double x1, double y1, double z1, double hw, double height, double e) {
        for (int i = 0, k = 0; i < boxes; i++, k += 6) {
            if (!sure[i]) {
                continue;
            }
            boolean end = box[k] < x1 + hw - e && box[k + 3] > x1 - hw + e && box[k + 1] < y1 + height - e
                    && box[k + 4] > y1 + e && box[k + 2] < z1 + hw - e && box[k + 5] > z1 - hw + e;
            if (!end) {
                continue;
            }
            boolean start = box[k] < x0 + hw && box[k + 3] > x0 - hw && box[k + 1] < y0 + height
                    && box[k + 4] > y0 && box[k + 2] < z0 + hw && box[k + 5] > z0 - hw;
            if (!start) {
                return true;
            }
        }
        return false;
    }
}
