package org.jestron.roseac.physics;

import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Box;
import org.jestron.roseac.world.ShapeTable;
import org.jestron.roseac.world.Traits;
import org.jestron.roseac.world.WorldView;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Kayitli bir hareket dosyasini fizik motorundan gecirir. */
final class Replay {

    interface Cheat {
        /** Konumu degistirir; tick: gonderilen sira. */
        void apply(int tick, double[] pos, boolean[] ground);
    }

    static final class MapWorld implements WorldView {
        final Map<Long, BlockInfo> blocks = new HashMap<>();

        static long key(int x, int y, int z) {
            return (long) (x + 100000) << 40 | (long) (z + 100000) << 12 | y + 1000;
        }

        @Override
        public BlockInfo at(int x, int y, int z) {
            BlockInfo b = blocks.get(key(x, y, z));
            return b == null ? BlockInfo.AIR : b;
        }

        @Override
        public boolean loaded(int x, int z) {
            return true;
        }
    }

    final MapWorld world = new MapWorld();
    final List<String[]> ticks = new ArrayList<>();
    double[] start;

    double maxOff;
    double sum;
    double advantage;
    double maxAdvantage;
    int flags;
    int spoof;
    int phase;
    int moves;
    double knockBest = -1;
    boolean verbose;

    static BlockInfo info(ShapeTable table, String data) {
        int b = data.indexOf('[');
        String name = b < 0 ? data : data.substring(0, b);
        Traits t = new Traits(name);
        Box[] boxes = table.find(data);
        if (boxes == null) {
            boxes = t.flags != 0 && !t.is(Traits.HONEY | Traits.SLIME) || name.equals("air") || name.equals("vine") ? BlockInfo.EMPTY : BlockInfo.CUBE;
        }
        double fluid = 0;
        if (t.is(Traits.WATER | Traits.LAVA)) {
            fluid = 8 / 9.0;
            int l = data.indexOf("level=");
            if (l >= 0) {
                int level = Integer.parseInt(data.substring(l + 6).replaceAll("[^0-9].*", ""));
                fluid = level >= 8 || level == 0 ? 8 / 9.0 : (8 - level) / 9.0;
            }
        }
        return new BlockInfo(t, boxes, fluid, data.contains("open=true"));
    }

    static Replay read(Reader in, ShapeTable table) throws IOException {
        Replay r = new Replay();
        Map<String, BlockInfo> cache = new HashMap<>();
        try (BufferedReader br = new BufferedReader(in)) {
            String line;
            while ((line = br.readLine()) != null) {
                String[] p = line.split(" ");
                if (p[0].equals("B")) {
                    r.world.blocks.put(MapWorld.key(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])),
                            cache.computeIfAbsent(p[4], k -> info(table, k)));
                } else if (p[0].equals("P")) {
                    r.start = new double[]{Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])};
                } else if (p[0].equals("T")) {
                    r.ticks.add(p);
                }
            }
        }
        return r;
    }

    void run(boolean coarse, Cheat cheat) {
        MovementEngine engine = new MovementEngine();
        MoveState s = new MoveState();
        s.teleport(start[0], start[1], start[2]);
        MoveInput in = new MoveInput();
        List<Knock> knocks = new ArrayList<>();
        int sprint = 99, sneak = 99, walk = 0, sneakFor = 0;
        int gap = 0;
        boolean hidden = false;
        double[] off = new double[3];
        int[] effects = null, before, old = new int[4];
        int changed = 0, attacks = 0;
        for (int i = 0; i < ticks.size(); i++) {
            String[] p = ticks.get(i);
            int type = Integer.parseInt(p[1]);
            sprint = p[8].equals("1") ? 0 : sprint + 1;
            walk = p[8].equals("0") ? 0 : walk + 1;
            sneak = p[9].equals("1") ? 0 : sneak + 1;
            sneakFor = p[9].equals("1") ? sneakFor + 1 : 0;
            // Iksirler, vurus ve geri tepme: hiz ziplama yavas-dusus havalanma vurus x y z
            if (p.length > 18) {
                before = effects == null ? new int[4] : effects;
                int[] now = new int[4];
                for (int e = 0; e < 4; e++) {
                    now[e] = Integer.parseInt(p[11 + e]);
                }
                if (effects == null || !Arrays.equals(now, effects)) {
                    changed = 0;
                    old = before;
                }
                effects = now;
                changed++;
                attacks += Integer.parseInt(p[15]);
                if (!p[16].equals("-")) {
                    Knock k = new Knock(Double.parseDouble(p[16]), Double.parseDouble(p[17]), Double.parseDouble(p[18]), true, 0, 0, true);
                    k.possible = true;
                    knocks.add(k);
                }
            }
            if (type < 0) {
                gap++;
                hidden = true;
                continue;
            }
            boolean pos = (type & 1) != 0;
            boolean ground = p[7].equals("1");
            double[] n = {s.x, s.y, s.z};
            if (pos) {
                n = new double[]{Double.parseDouble(p[2]), Double.parseDouble(p[3]), Double.parseDouble(p[4])};
            }
            boolean[] g = {ground};
            if (cheat != null) {
                double[] real = n.clone();
                n[0] += off[0];
                n[1] += off[1];
                n[2] += off[2];
                cheat.apply(i, n, g);
                off[0] = n[0] - real[0];
                off[1] = n[1] - real[1];
                off[2] = n[2] - real[2];
                pos = true;
            }
            s.lastYaw = s.yaw;
            s.lastPitch = s.pitch;
            if ((type & 2) != 0) {
                s.yaw = Float.parseFloat(p[5]);
                s.pitch = Float.parseFloat(p[6]);
            }
            in.reset();
            in.sprintMaybe = sprint <= 2;
            in.walkMaybe = walk <= 2;
            in.sneakMaybe = sneak <= 2;
            in.sneakSure = sneakFor > 3;
            in.jumps.add((double) 0.42f);
            if (effects != null) {
                int[] prev = changed <= 3 ? old : effects;
                in.walkSpeed = 0.1 * (1 + 0.2 * Math.max(effects[0], prev[0]));
                for (int j = 1; j <= Math.max(effects[1], prev[1]); j++) {
                    in.jumps.add(0.42f + 0.1 * j);
                }
                in.slowFallMaybe = effects[2] + prev[2] > 0;
                in.slowFallSure = effects[2] > 0 && prev[2] > 0;
                if (effects[3] + prev[3] > 0) {
                    in.levitation.add(effects[3]);
                    if (prev[3] != effects[3]) {
                        in.levitation.add(prev[3]);
                    }
                }
                in.attacks = attacks;
                attacks = 0;
            }
            in.coarse = coarse;
            in.position = pos;
            in.hidden = hidden;
            MoveResult r = engine.move(s, in, world, n[0], n[1], n[2], knocks);
            hidden = !pos;
            for (int k = 0; k < r.knocksUsed && !knocks.isEmpty(); k++) {
                knocks.remove(0);
            }
            gap = 0;
            moves++;
            double t = r.total();
            sum += t;
            maxOff = Math.max(maxOff, t);
            advantage = Math.max(0, advantage * 0.99 + (t > 0.004 ? t : 0) - 0.0005);
            maxAdvantage = Math.max(maxAdvantage, advantage);
            if (g[0] && !r.groundPossible) {
                spoof++;
                if (verbose) {
                    System.out.printf("  tik %d SAHTEYER d=(%.4f %.4f %.4f) zem=%.4f%n", i, r.dx, r.dy, r.dz, r.floor);
                }
            }
            if (r.phased || r.sunk) {
                phase++;
                if (verbose) {
                    System.out.printf("  tik %d DUVAR sunk=%s d=(%.4f %.4f %.4f)%n", i, r.sunk, r.dx, r.dy, r.dz);
                }
            }
            if (t > 0.004) {
                flags++;
                if (verbose && flags < 12) {
                    System.out.printf("  tik %d h=%.4f v=%.4f mod=%s d=(%.4f %.4f %.4f) bekY=%.4f yer=%s zem=%.4f poz=(%.3f %.3f %.3f) gizli=%s%n",
                            i, r.h, r.v, r.mode, r.dx, r.dy, r.dz, r.expectedY, r.wasGround, r.floor, n[0], n[1], n[2], in.hidden);
                }
            }
        }
    }
}
