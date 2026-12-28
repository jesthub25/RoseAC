package org.jestron.roseac.physics;

import org.jestron.roseac.data.Lagged;
import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Traits;
import org.jestron.roseac.world.WorldView;
import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Elytra: gercek istemcinin tik sirasiyla (vurus, ziplama, suzulme, hareket, roket) uretilen yasal ucusta sapma olmamali. */
public class GlideTest {

    /** Duz zemin, arada kuleler. */
    private static final class Plain implements WorldView {
        final BlockInfo stone = new BlockInfo(Traits.STONE, BlockInfo.CUBE, 0, false);

        static int top(int x, int z) {
            int h = (x * 73856093 ^ z * 19349663) >>> 3;
            return Math.floorMod(x, 9) < 2 && Math.floorMod(z, 9) < 2 && (Math.floorDiv(x, 9) * 31 + Math.floorDiv(z, 9) * 17 & 3) == 0
                    ? 66 + Math.floorMod(Math.floorDiv(x, 9) * 7 + Math.floorDiv(z, 9) * 13, 20) : 63;
        }

        @Override
        public BlockInfo at(int x, int y, int z) {
            return y <= top(x, z) ? stone : BlockInfo.AIR;
        }

        @Override
        public boolean loaded(int x, int z) {
            return true;
        }
    }

    private final WorldView world = new Plain();
    private final Random random;
    private final int lag;

    // Istemci
    private double x = 4.5, y = 64, z = 4.5, dx, dy, dz;
    private float yaw, pitch;
    private boolean ground = true, flying, sprint, jumpKey;
    private int jumpDelay;
    private boolean lands;
    private int speed;
    private final List<int[]> rockets = new ArrayList<>();

    // Sunucu
    private boolean serverFlying, serverGround = true;
    private final List<Integer> ends = new ArrayList<>();
    private final Lagged gliding = new Lagged(0);
    private final Deque<int[]> toClient = new ArrayDeque<>();
    private int glideRequest = -100, glideUntil = -100;

    // Denetim
    private final MovementEngine engine = new MovementEngine();
    private final MoveState s = new MoveState();
    private final MoveInput in = new MoveInput();
    private final List<Knock> knocks = new ArrayList<>();
    double worst;
    int bad, flights, boosts, hits, walls;
    final StringBuilder log = new StringBuilder();

    public GlideTest() {
        this(1, 1);
    }

    private GlideTest(long seed, int lag) {
        random = new Random(seed);
        this.lag = lag;
        s.teleport(x, y, z);
    }

    private double floor(double px, double pz) {
        double t = -100;
        for (int bx = (int) Math.floor(px - 0.3 + 1e-7); bx <= (int) Math.floor(px + 0.3 - 1e-7); bx++) {
            for (int bz = (int) Math.floor(pz - 0.3 + 1e-7); bz <= (int) Math.floor(pz + 0.3 - 1e-7); bz++) {
                t = Math.max(t, Plain.top(bx, bz) + 1);
            }
        }
        return t;
    }

    /** Sutunlar yukari dogru kesintisiz: carpisma dikey, sonra yatay eksenler. */
    private void collide() {
        double wy = dy, wx = dx, wz = dz;
        double under = floor(x, z);
        if (y + wy < under) {
            wy = under - y;
        }
        double ny = y + wy;
        boolean first = Math.abs(wx) >= Math.abs(wz);
        for (int i = 0; i < 2; i++) {
            if ((i == 0) == first) {
                wx = slide(wx, true, ny, first ? 0 : wz);
            } else {
                wz = slide(wz, false, ny, first ? wx : 0);
            }
        }
        ground = wy != dy && dy < 0;
        x += wx;
        y = ny;
        z += wz;
        if (wy != dy) {
            dy = 0;
        }
        if (wx != dx) {
            dx = 0;
        }
        if (wz != dz) {
            dz = 0;
        }
    }

    private double slide(double want, boolean alongX, double at, double other) {
        int steps = (int) Math.ceil(Math.abs(want) / 0.05) + 1;
        for (int i = 1; i <= steps; i++) {
            double w = want * i / steps;
            if (floor(alongX ? x + w : x + other, alongX ? z + other : z + w) > at + 1e-7) {
                // Blok yuzune yasla
                double c = alongX ? x : z, face = want > 0 ? Math.floor(c + w + 0.3) - 0.3 : Math.ceil(c + w - 0.3) + 0.3;
                double r = face - c;
                return want > 0 ? Math.max(0, Math.min(want, r)) : Math.min(0, Math.max(want, r));
            }
        }
        return want;
    }

    private void look(double turn) {
        yaw += (float) (random.nextGaussian() * turn);
        pitch = (float) Math.max(-90, Math.min(90, pitch + random.nextGaussian() * turn * 0.6));
    }

    private void glide() {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch), cp = Math.cos(rp);
        double lx = -Math.sin(ry) * cp, lz = Math.cos(ry) * cp, flat = Math.sqrt(lx * lx + lz * lz), v = Math.sqrt(dx * dx + dz * dz), lift = cp * cp;
        dy += 0.08 * (-1 + lift * 0.75);
        if (dy < 0 && flat > 0) {
            double i = dy * -0.1 * lift;
            dx += lx * i / flat;
            dy += i;
            dz += lz * i / flat;
        }
        if (rp < 0 && flat > 0) {
            double i = v * -Math.sin(rp) * 0.04;
            dx -= lx * i / flat;
            dy += i * 3.2;
            dz -= lz * i / flat;
        }
        if (flat > 0) {
            dx += (lx / flat * v - dx) * 0.1;
            dz += (lz / flat * v - dz) * 0.1;
        }
        dx *= 0.99;
        dy *= 0.98;
        dz *= 0.99;
        collide();
    }

    private void walk() {
        double w = 0.1 * (1 + 0.2 * speed), fr = ground ? 0.6 : 1, accel = ground ? w * (sprint ? 1.3 : 1) : sprint ? 0.026 : 0.02;
        double ry = Math.toRadians(yaw);
        dx += -Math.sin(ry) * accel * 0.98;
        dz += Math.cos(ry) * accel * 0.98;
        boolean was = ground;
        collide();
        dy = (dy - 0.08) * 0.98;
        dx *= was ? fr * 0.91 : 0.91;
        dz *= was ? fr * 0.91 : 0.91;
    }

    void run(int ticks) {
        int style = 0;
        double[] knock = null;
        int knockAt = -1;
        for (int c = 0; c < ticks; c++) {
            int server = c + lag;
            // Sunucudan gelenler
            while (!toClient.isEmpty() && toClient.peek()[0] <= c) {
                flying = toClient.poll()[1] == 1;
            }
            if (c % 60 == 0) {
                style = random.nextInt(4);
                speed = random.nextInt(3);
            }
            look(style == 0 ? 2 : style == 1 ? 12 : style == 2 ? 35 : 5);
            if (y > 130) {
                pitch = Math.max(pitch, 20);
            }
            if (knock != null && knockAt == c) {
                dx = knock[0];
                dy = knock[1];
                dz = knock[2];
            }
            start = new double[]{dx, dy, dz};
            // Vurus
            int attacks = 0;
            if (random.nextInt(style == 3 ? 3 : 12) == 0) {
                attacks = 1;
                hits++;
                if (sprint || random.nextInt(4) == 0) {
                    dx *= 0.6;
                    dz *= 0.6;
                    sprint = false;
                }
            }
            boolean rocket = flying && random.nextInt(style == 1 ? 8 : 25) == 0;
            int power = 1 + random.nextInt(3);
            // aiStep
            if (!sprint && random.nextInt(3) > 0) {
                sprint = true;
            }
            boolean was = jumpKey;
            jumpKey = random.nextInt(style == 2 ? 2 : 4) > 0;
            boolean request = false;
            if (jumpKey && !was && !ground && !flying) {
                flying = true;
                request = true;
                flights++;
            }
            if (jumpDelay > 0) {
                jumpDelay--;
            }
            dx = Math.abs(dx) < 0.003 ? 0 : dx;
            dy = Math.abs(dy) < 0.003 ? 0 : dy;
            dz = Math.abs(dz) < 0.003 ? 0 : dz;
            if (!jumpKey) {
                jumpDelay = 0;
            } else if (ground && jumpDelay == 0) {
                dy = Math.max(0.42f, dy);
                if (sprint) {
                    dx -= Math.sin(Math.toRadians(yaw)) * 0.2;
                    dz += Math.cos(Math.toRadians(yaw)) * 0.2;
                }
                jumpDelay = 10;
            }
            boolean glided = flying;
            if (flying) {
                glide();
                // Bazi istemciler yere degince sunucuyu beklemeden suzulmeyi birakir
                flying &= !(ground && lands);
            } else {
                walk();
            }
            for (int i = rockets.size() - 1; i >= 0; i--) {
                int[] r = rockets.get(i);
                if (c >= r[1]) {
                    rockets.remove(i);
                } else if (c >= r[0] && flying) {
                    double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
                    double lx = -Math.sin(ry) * Math.cos(rp), ly = -Math.sin(rp), lz = Math.cos(ry) * Math.cos(rp);
                    dx += lx * 0.1 + (lx * 1.5 - dx) * 0.5;
                    dy += ly * 0.1 + (ly * 1.5 - dy) * 0.5;
                    dz += lz * 0.1 + (lz * 1.5 - dz) * 0.5;
                }
            }
            // Sunucu bu tikin paketlerini isler
            if (rocket && serverFlying) {
                boosts++;
                ends.add(server + 10 * (power + 1) + 25 + 2 * lag);
                rockets.add(new int[]{server + lag, server + lag + 10 * (power + 1) + random.nextInt(12)});
            }
            if (request) {
                glideRequest = c;
                glideUntil = c + 4 + Math.min(20, 2 * lag + 1);
                if (!serverGround && !serverFlying) {
                    serverFlying = true;
                    toClient.add(new int[]{server + lag, 1});
                }
            }
            judge(c, server, attacks, glided);
            serverGround = ground;
            if (serverFlying && serverGround) {
                serverFlying = false;
                toClient.add(new int[]{server + lag, 0});
            }
            gliding.set(serverFlying ? 1 : 0, server);
            if (random.nextInt(90) == 0 && knocks.isEmpty()) {
                knock = new double[]{random.nextGaussian() * 0.4, 0.36, random.nextGaussian() * 0.4};
                knockAt = server + lag;
                knocks.add(new Knock(knock[0], knock[1], knock[2], true, server, server + 1, true));
            }
        }
    }

    private void judge(int c, int server, int attacks, boolean glided) {
        int acked = server - 2 * lag;
        gliding.prune(acked);
        for (Knock k : knocks) {
            k.possible |= acked >= k.before;
            k.certain |= acked >= k.after;
        }
        s.lastYaw = s.yaw;
        s.lastPitch = s.pitch;
        s.yaw = yaw;
        s.pitch = pitch;
        String had = Boolean.getBoolean("iz") ? candidates() : "";
        in.reset();
        in.walkSpeed = 0.1 * 1.4;
        in.sprintMaybe = true;
        in.jumps.add((double) 0.42f);
        in.glideMaybe = gliding.max() > 0 || c <= glideUntil;
        in.glideSure = gliding.min() > 0 && c - glideRequest > 4;
        in.rockets = in.glideMaybe ? Math.min(10, (int) ends.stream().filter(e -> e >= server).count()) : 0;
        in.attacks = attacks;
        in.lowHeight = in.glideMaybe ? 0.6 : 1.8;
        double ox = s.x, oy = s.y, oz = s.z;
        MoveResult r = engine.move(s, in, world, x, y, z, knocks);
        for (int i = 0; i < r.knocksUsed && !knocks.isEmpty(); i++) {
            knocks.remove(0);
        }
        knocks.removeIf(k -> k.certain && k.measured);
        worst = Math.max(worst, r.total());
        walls += r.phased || r.sunk ? 1 : 0;
        if (r.total() > 0.004) {
            bad++;
            if (log.length() < 3000) {
                log.append(String.format(Locale.ROOT, "tik %d sapma=%.3f (%.3f %.3f) mod=%s suzulen=%s yer=%s belki=%s kesin=%s roket=%d/%d vurus=%d itme=%d d=(%.3f %.3f %.3f) bakis=%.0f/%.0f %s%n", c, r.total(), r.h, r.v, r.mode,
                        glided, r.wasGround, in.glideMaybe, in.glideSure, rockets.stream().filter(q -> c >= q[0] && c < q[1]).count(), in.rockets, attacks, r.knocksUsed, x - ox, y - oy, z - oz, yaw, pitch, had));
            }
        }
    }

    private double[] start = new double[3];

    private String candidates() {
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT, "gercek (%.4f %.4f %.4f) aday", start[0], start[1], start[2]));
        for (int i = 0; i < s.count; i++) {
            b.append(String.format(Locale.ROOT, " (%.4f %.4f %.4f)", s.vx[i], s.vy[i], s.vz[i]));
        }
        return b.toString();
    }

    @Test
    public void vanillaFlightIsClean() {
        StringBuilder all = new StringBuilder();
        int flights = 0, boosts = 0, hits = 0, bad = 0;
        double worst = 0;
        for (int seed = 0; seed < 60; seed++) {
            GlideTest t = new GlideTest(seed, seed % 5);
            t.lands = seed % 2 == 1;
            t.run(3000);
            flights += t.flights;
            boosts += t.boosts;
            hits += t.hits;
            bad += t.bad;
            worst = Math.max(worst, t.worst);
            assertEquals("duvar, tohum " + seed, 0, t.walls);
            if (t.bad > 0 && all.length() < 6000) {
                all.append("tohum ").append(seed).append(": ").append(t.bad).append('\n').append(t.log);
            }
        }
        assertTrue("ucus=" + flights + " roket=" + boosts + " vurus=" + hits, flights > 300 && boosts > 300 && hits > 300);
        assertEquals(all.toString(), 0, worst, 0.004);
    }

    /** Hoggorulen her sey yalnizca fisek, vurus ve carpisma kadardir: elytra hilesi hala birikir. */
    @Test
    public void glideCheatsAreDetected() {
        // Havada asili kalma, fiseksiz sabit hiz, fisekle fazla hiz, duz yukari
        double[][] moves = {{0, 0, 0}, {0, 0, 1.6}, {0, 0, 2.6}, {0, 0.6, 0.2}};
        int[] rockets = {0, 0, 2, 0};
        for (int m = 0; m < moves.length; m++) {
            MovementEngine e = new MovementEngine();
            MoveState st = new MoveState();
            MoveInput i = new MoveInput();
            st.teleport(6.5, 100, 6.5);
            double sum = 0;
            for (int t = 0; t < 30; t++) {
                i.reset();
                i.jumps.add((double) 0.42f);
                i.sprintMaybe = true;
                i.glideMaybe = true;
                i.glideSure = true;
                i.rockets = rockets[m];
                i.attacks = 1;
                i.lowHeight = 0.6;
                sum += e.move(st, i, world, st.x + moves[m][0], st.y + moves[m][1], st.z + moves[m][2], new ArrayList<>()).total();
            }
            assertTrue("hile " + m + " toplam=" + sum, sum > 0.4);
        }
    }
}
