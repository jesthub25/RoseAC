package org.jestron.roseac.physics;

import org.jestron.roseac.physics.MoveResult.Mode;
import org.jestron.roseac.world.WorldView;

import java.util.List;

/**
 * Istemcinin hareket kodunu tersten isletir: onceki tikin hizindan bu tikte mumkun olan hareketleri cikarir,
 * gercek hareketin en yakin olasi harekete uzakligini olcer. Birden fazla olasilik (gecikme, belirsiz blok) ayni
 * anda takip edilir; sonuc her zaman oyuncu lehine olan en kucuk sapmadir.
 */
public final class MovementEngine {

    private static final double GROUND_ACCEL = 0.21600002;
    private static final int MAX_HYPO = 96;

    private final Env env = new Env();
    private final MoveResult out = new MoveResult();

    // Aday sonuclari
    private final double[] hOff = new double[MAX_HYPO];
    private final double[] hInertia = new double[MAX_HYPO];
    private final double[] hFree = new double[MAX_HYPO];
    private final double[] hExpect = new double[MAX_HYPO];
    private final Mode[] hMode = new Mode[MAX_HYPO];
    private final boolean[] hStep = new boolean[MAX_HYPO];
    private int hypos;

    private double best;
    private double bestSlow;

    // Tik boyunca sabit degerler
    private double dx, dy, dz;
    private double tolH, tolV;
    private double downSure, downAny, upSure, upAny;
    private boolean stepTop;
    /** Degerlendirilen aday tike yerde mi basliyor. */
    private boolean evalGround;
    private boolean hopWall;
    private double pushed;
    /** Suzulme bir engelin yaninda basliyor: onceki tikte ona carpmis olabilir. */
    private boolean besideWall;
    private double speedBefore;
    private MoveInput in;

    /** Hareketi degerlendirir ve durumu bir sonraki tike tasir. */
    public MoveResult move(MoveState s, MoveInput input, WorldView world, double nx, double ny, double nz, List<Knock> knocks) {
        in = input;
        out.reset();
        hypos = 0;
        best = Double.MAX_VALUE;
        bestSlow = Double.MAX_VALUE;
        double x0 = s.x, y0 = s.y, z0 = s.z;
        speedBefore = s.speed();
        dx = nx - x0;
        dy = ny - y0;
        dz = nz - z0;
        out.dx = dx;
        out.dy = dy;
        out.dz = dz;
        out.wasGround = s.ground;
        env.scan(world, in, x0, y0, z0, nx, ny, nz);
        if (!env.loaded || env.alien) {
            out.skipped = true;
            s.x = nx;
            s.y = ny;
            s.z = nz;
            s.resetVelocity();
            return out;
        }
        double hw = in.halfWidth;
        tolH = 0.0005 + in.extraH;
        tolV = 0.0005 + in.extraV;
        if (in.hidden) {
            tolH += in.coarse ? 0.07 : 0.002;
            tolV += in.coarse ? in.position ? 0.035 : 0.065 : 0.002;
        } else if (!in.position) {
            tolH += in.coarse ? 0.031 : 0.001;
            tolV += in.coarse ? 0.031 : 0.001;
        }
        if (in.hidden && in.coarse && (env.lavaNear || env.waterNear)) {
            // Sivida gizli kalan tiklerde yuzme her tik 0.04 kaldirir
            tolV += 0.04;
        }
        if (in.hidden && !in.levitation.isEmpty()) {
            tolV += 0.04;
        }
        if (s.carry > 0) {
            tolH += s.carry;
            tolV += s.carry;
        }
        double oldCarry = s.carry;
        s.carry = in.coarse && in.position && in.hidden ? 0.045 : 0;
        if (in.sneakMaybe && oldCarry > 0 && s.carryTicks > 0) {
            s.carryTicks--;
            s.carry = Math.max(s.carry, oldCarry * 0.91);
        }
        double edge = in.hidden && in.coarse ? 0.032 : 1.0E-6;
        downSure = env.floorBelow(x0, y0, z0, hw, -edge, true);
        downAny = env.floorBelow(x0, y0, z0, hw, edge, false);
        upSure = env.ceilingAbove(x0, y0 + in.lowHeight, z0, hw, -edge, true);
        upAny = env.ceilingAbove(x0, y0 + in.tallHeight, z0, hw, edge, false);
        stepTop = dy <= in.stepHeight + 0.001 && env.topAt(nx, nz, nx, nz, hw, 0.001, ny - 0.002, ny + 0.002)
                || !in.position && in.coarse && env.topAt(nx, nz, nx, nz, hw, 0.03, ny - 0.035, ny + 0.035);
        int walls = env.walls(nx, ny, nz, hw, in.tallHeight, 0.08);
        hopWall = (env.waterNear || env.lavaNear) && env.near(nx, ny, nz, hw + 0.4, in.tallHeight);
        out.nearWall = walls != 0;
        besideWall = in.glideMaybe && env.walls(x0, y0 - 0.5, z0, hw, in.tallHeight + 1, 0.08) != 0;
        out.nearDynamic = env.dynamic;
        out.webNear = env.web;
        out.waterNear = env.waterNear || env.lavaNear;
        out.honeyNear = env.honey;
        out.friction = env.friction[0];

        int possible = 0;
        for (int i = 0; i < knocks.size() && knocks.get(i).possible; i++) {
            possible = i + 1;
        }
        int bestKnocks = 0;
        for (int p = possible; p >= 0; p--) {
            double before = best;
            candidates(s, knocks, p);
            if (best < before - 0.004 || p == possible) {
                bestKnocks = best < before ? p : bestKnocks;
            }
        }
        for (int i = 0; i < possible; i++) {
            Knock k = knocks.get(i);
            if (in.position) {
                k.best = Math.min(k.best, strictKnock(s, k, walls));
                k.measured = true;
            }
        }
        out.knocksUsed = bestKnocks;
        pushed = bestKnocks > 0 ? knocks.get(bestKnocks - 1).horizontal() : 0;
        out.slowH = Math.max(0, bestSlow - best);
        out.floorEnd = env.floorBelow(nx, ny, nz, hw, 0.001, false);
        out.floor = Math.min(downAny, out.floorEnd);
        double groundTol = in.coarse ? 0.035 : 0.004;
        out.groundPossible = env.topAt(x0, z0, nx, nz, hw, in.coarse ? 0.035 : 0.01, ny - groundTol, ny + (in.coarse && !in.position ? 0.035 : 0.004))
                // Kenardan inerken basarisiz adim denemesi istemciye bir tik daha "yerdeyim" dedirtir; dusme mesafesi daha baslamamistir
                || dy < 0 && downAny < -dy - 1.0E-4
                || (s.ground || s.groundMaybe) && dy < 0 && (dy > -0.1 || bestKnocks > 0 && dy > -0.4);
        out.phased = in.position && env.entered(x0, y0, z0, nx, ny, nz, hw, Math.min(in.lowHeight, 1.4), in.coarse ? 0.1 : 0.05);
        out.sunk = in.position && dy < -0.04 && env.sunk(x0, y0, z0, nx, ny, nz, hw);
        finish(s, nx, ny, nz, walls);
        return out;
    }

    // ------------------------------------------------------------------ adaylar

    private void candidates(MoveState s, List<Knock> knocks, int applied) {
        for (int i = 0; i < s.count; i++) {
            double vx = s.vx[i], vy = s.vy[i], vz = s.vz[i];
            boolean replaced = false;
            for (int k = 0; k < applied; k++) {
                Knock n = knocks.get(k);
                if (n.set) {
                    vx = n.x;
                    vy = n.y;
                    vz = n.z;
                    replaced = true;
                } else {
                    vx += n.x;
                    vy += n.y;
                    vz += n.z;
                }
            }
            slowed(s, vx, vy, vz, applied);
            if (in.rockets > 0) {
                rocketed(s, vx, vy, vz, applied);
            }
            if (s.pend != 0) {
                candidate(s, vx, s.pend + vy, vz, applied);
            }
            if (in.hidden) {
                // Tepe noktasinda birkac tik ust uste esigin altinda kalabilir: gizli yol birikir
                double off = s.pend, v = vy, w = vy;
                for (int h = 0; h < 3 && Math.abs(off + v) < 0.032; h++) {
                    off += v;
                    v = (v - in.gravity) * 0.98;
                    candidate(s, vx, v, vz, applied);
                    if (h > 0 || s.pend != 0) {
                        candidate(s, vx, off + v, vz, applied);
                    }
                }
                if (in.slowFallMaybe && Math.abs(w) < 0.032) {
                    candidate(s, vx, (w - 0.01) * 0.98, vz, applied);
                }
            }
            if (replaced) {
                break;
            }
        }
    }

    /** Kosarken (ya da savurmali) vurus yatay hizi 0.6'ya indirir. */
    private void slowed(MoveState s, double vx, double vy, double vz, int applied) {
        double slow = 1;
        for (int a = 0; a <= Math.min(in.attacks, 3); a++) {
            candidate(s, vx * slow, vy, vz * slow, applied);
            slow *= 0.6;
        }
    }

    /**
     * Havai fisek itmesi. Fisek oyuncudan sonra islenir: itme onceki tikin bakisiyla o tikin sonunda verilir, vurusun
     * yavaslatmasi ve suzulmenin bitmesi ondan sonra gelir. Tersine sirada (fisek once) itme bu tikin bakisiyladir.
     */
    private void rocketed(MoveState s, double vx, double vy, double vz, int applied) {
        double[] v = {vx, vy, vz};
        for (int r = 0; r < in.rockets; r++) {
            rocket(v, s.lastYaw, s.lastPitch);
            slowed(s, v[0], v[1], v[2], applied);
        }
        double slow = 1;
        for (int a = 0; a <= Math.min(in.attacks, 3); a++) {
            v[0] = vx * slow;
            v[1] = vy;
            v[2] = vz * slow;
            for (int r = 0; r < in.rockets; r++) {
                rocket(v, s.yaw, s.pitch);
                candidate(s, v[0], v[1], v[2], applied);
            }
            slow *= 0.6;
        }
    }

    private static double zero(double v) {
        return Math.abs(v) < 0.003 ? 0 : v;
    }

    private void candidate(MoveState s, double vx, double vy, double vz, int applied) {
        vx = zero(vx);
        vy = zero(vy);
        vz = zero(vz);
        if (in.glideMaybe) {
            glide(s, vx, vy, vz);
            if (besideWall) {
                glide(s, 0, vy, vz);
                glide(s, vx, vy, 0);
            }
        }
        // Yere degen, tirmanan ya da havalanan istemci suzulmeyi sunucudan once birakabilir
        if (in.glideSure && !env.climbMaybe && !s.ground && !s.groundMaybe && in.levitation.isEmpty()) {
            return;
        }
        boolean water = env.water > -0.03, lava = env.lava > -0.03;
        evalGround = s.ground || s.groundMaybe;
        if (water) {
            fluid(s, vx, vy, vz, Mode.WATER);
        }
        if (lava) {
            fluid(s, vx, vy, vz, Mode.LAVA);
        }
        // 1.12 ve alti istemci sivinin icinde sayilmak icin 0.4 blok daha derine girmis olmali
        double deep = in.protocol < 393 ? 0.45 : 0.03;
        if (env.waterSure > deep || env.lavaSure > deep) {
            return;
        }
        if (s.ground || s.groundMaybe) {
            evalGround = true;
            for (int f = 0; f < env.frictions; f++) {
                double fr = env.friction[f];
                double accel = in.walkSpeed * (in.sprintMaybe ? 1.3 : 1) * GROUND_ACCEL / (fr * fr * fr);
                land(vx, vy, vz, accel, fr * 0.91, false);
                for (int j = 0; j < in.jumps.size(); j++) {
                    double power = in.jumps.get(j);
                    jump(s, vx, vy, vz, accel, fr * 0.91, power);
                    if (env.honeyFloor) {
                        jump(s, vx, vy, vz, accel, fr * 0.91, power * 0.5);
                        if (power > 0.43) {
                            // Bal yalnizca temel gucu yariya indirir, iksirin payi tam kalir
                            jump(s, vx, vy, vz, accel, fr * 0.91, power - 0.21);
                        }
                    }
                }
            }
        }
        evalGround = false;
        if (!s.ground) {
            land(vx, vy, vz, in.sprintMaybe ? 0.026 : 0.02, 0.91, false);
        }
    }

    private void jump(MoveState s, double vx, double vy, double vz, double accel, double inertia, double power) {
        leap(s, vx, Math.max(power, vy), vz, accel, inertia);
        if (vy > power) {
            // 1.20.6 ve oncesi ziplama yukari hizi (slime, itme) korumaz, yerine gecer
            leap(s, vx, power, vz, accel, inertia);
        }
    }

    private void leap(MoveState s, double vx, double y, double vz, double accel, double inertia) {
        if (in.sprintMaybe) {
            double r = Math.toRadians(s.yaw);
            land(vx - Math.sin(r) * 0.2, y, vz + Math.cos(r) * 0.2, accel, inertia, true);
            if (s.lastYaw != s.yaw) {
                // Bakis paketi bazen (sag tik, yuk altindaki istemci) hareketten sonraki bakisi tasir
                r = Math.toRadians(s.lastYaw);
                land(vx - Math.sin(r) * 0.2, y, vz + Math.cos(r) * 0.2, accel, inertia, true);
            }
        }
        if (in.walkMaybe) {
            land(vx, y, vz, accel, inertia, true);
        }
    }

    private void land(double vx, double vy, double vz, double accel, double inertia, boolean jumping) {
        if (!env.stuckSure || in.coarse && in.hidden) {
            if (env.climbMaybe) {
                climb(vx, vy, vz, accel, inertia, jumping);
            }
            if (!env.climbSure) {
                double lo = clipLow(vy), hi = clipHigh(vy);
                score(vx, vy, vz, lo, hi, accel, inertia, Mode.NORMAL, jumping);
            }
        }
        if (env.stuckMaybe) {
            double y = vy * env.stuckV;
            score(vx * env.stuckH, y, vz * env.stuckH, clipLow(y), clipHigh(y), accel * env.stuckH, inertia, Mode.STUCK, jumping);
        }
    }

    private void climb(double vx, double vy, double vz, double accel, double inertia, boolean jumping) {
        double y = Math.max(vy, -0.15);
        double lo = clipLow(y), hi = clipHigh(y);
        if (in.sneakMaybe && y < 0) {
            hi = Math.max(hi, 0);
        }
        if (env.powder) {
            hi = Math.max(hi, 0.3);
        }
        score(clamp(vx), y, clamp(vz), lo, hi, accel, inertia, Mode.CLIMB, jumping);
    }

    private static double clamp(double v) {
        return Math.max(-0.15, Math.min(0.15, v));
    }

    private double clipLow(double v) {
        return v < 0 ? Math.max(v, -downSure) : Math.min(v, upAny);
    }

    private double clipHigh(double v) {
        return v < 0 ? Math.max(v, -downAny) : Math.min(v, upSure);
    }

    private void fluid(MoveState s, double vx, double vy, double vz, Mode mode) {
        double accel, inertia, lo, hi;
        boolean ground = s.ground || s.groundMaybe;
        if (mode == Mode.WATER) {
            accel = 0.02;
            inertia = in.sprintMaybe ? 0.9 : 0.8;
            double strider = Math.min(3, in.depthStrider);
            if (strider > 0) {
                inertia += (0.546 - inertia) * strider / 3;
                accel += (in.walkSpeed * (in.sprintMaybe ? 1.3 : 1) - accel) * strider / 3;
            }
            if (in.dolphin) {
                inertia = 0.96;
            }
            lo = vy - 0.06;
            hi = vy + 0.06;
            if (in.sprintMaybe) {
                double a = -Math.sin(Math.toRadians(s.pitch)), b = -Math.sin(Math.toRadians(s.lastPitch));
                lo = Math.min(lo, vy + (Math.min(a, b) - vy) * 0.085 - 0.06);
                hi = Math.max(hi, vy + (Math.max(a, b) - vy) * 0.085 + 0.06);
            }
            accel += 0.016;
        } else {
            accel = 0.02 + 0.009;
            inertia = 0.5;
            lo = vy - 0.06;
            hi = vy + 0.06;
        }
        if (env.bubble) {
            lo = Math.min(lo - 0.15, -0.95);
            hi = Math.max(hi + 0.2, 0.75);
            hi = Math.min(hi, 1.9);
        }
        if (in.sneakMaybe) {
            lo -= 0.04;
        }
        if (ground && (mode == Mode.WATER ? env.waterSure : env.lavaSure) < 0.5) {
            double r = Math.toRadians(s.yaw);
            for (int j = 0; j < in.jumps.size(); j++) {
                double p = in.jumps.get(j);
                double low = clipLow(p - (in.sneakMaybe ? 0.06 : 0.02)), high = clipHigh(p + 0.02);
                score(vx, p, vz, low, high, accel, inertia, mode, true);
                if (in.sprintMaybe) {
                    score(vx - Math.sin(r) * 0.2, p, vz + Math.cos(r) * 0.2, low, high, accel, inertia, mode, true);
                }
            }
        }
        score(vx, vy, vz, clipLow(lo), Math.max(clipHigh(hi), 0 >= lo && downAny < 0.1 ? 0 : -1), accel, inertia, mode, false);
    }

    private void glide(MoveState s, double vx, double vy, double vz) {
        glideOnce(s.yaw, s.pitch, vx, vy, vz, false);
        if (s.ground || s.groundMaybe) {
            // Yere degip sicrayan istemci, sunucu suzulmeyi kapatana kadar ayni tikte hem ziplar hem suzulur
            double r = Math.toRadians(s.yaw);
            for (int j = 0; j < in.jumps.size(); j++) {
                double y = Math.max(in.jumps.get(j), vy);
                glideOnce(s.yaw, s.pitch, vx, y, vz, true);
                if (in.sprintMaybe) {
                    glideOnce(s.yaw, s.pitch, vx - Math.sin(r) * 0.2, y, vz + Math.cos(r) * 0.2, true);
                }
            }
        }
    }

    private static void rocket(double[] v, float yaw, float pitch) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double lx = -Math.sin(ry) * Math.cos(rp), ly = -Math.sin(rp), lz = Math.cos(ry) * Math.cos(rp);
        v[0] += lx * 0.1 + (lx * 1.5 - v[0]) * 0.5;
        v[1] += ly * 0.1 + (ly * 1.5 - v[1]) * 0.5;
        v[2] += lz * 0.1 + (lz * 1.5 - v[2]) * 0.5;
    }

    private void glideOnce(float yaw, float pitch, double vx, double vy, double vz, boolean jumping) {
        glideOnce(yaw, pitch, vx, vy, vz, in.gravity, jumping);
        if (in.slowFallMaybe && vy <= 0) {
            glideOnce(yaw, pitch, vx, vy, vz, 0.01, jumping);
        }
    }

    private void glideOnce(float yaw, float pitch, double vx, double vy, double vz, double g, boolean jumping) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double cp = Math.cos(rp);
        // Tam asagi ya da yukari bakarken de istemcinin bakis vektorunun yatay payi sifir degildir: yon hep yaw'dan gelir
        double hx = -Math.sin(ry), hz = Math.cos(ry);
        double speed = Math.sqrt(vx * vx + vz * vz);
        double lift = cp * cp;
        double x = vx, y = vy + g * (-1 + lift * 0.75), z = vz;
        if (y < 0) {
            double d = y * -0.1 * lift;
            x += hx * d;
            y += d;
            z += hz * d;
        }
        if (rp < 0) {
            double d = speed * -Math.sin(rp) * 0.04;
            x -= hx * d;
            y += d * 3.2;
            z -= hz * d;
        }
        x += (hx * speed - x) * 0.1;
        z += (hz * speed - z) * 0.1;
        x *= 0.99;
        y *= 0.98;
        z *= 0.99;
        score(x, y, z, clipLow(y), clipHigh(y), 0.003, 1, Mode.GLIDE, jumping);
    }

    // ------------------------------------------------------------------ puanlama

    /** Yolda ayaktan yuksek bir engel var: istemci ona adim atmayi dener. */
    private boolean ledge(MoveState s, double nx, double nz) {
        return env.near((s.x + nx) / 2, s.y + 0.32, (s.z + nz) / 2, in.halfWidth + Math.max(Math.abs(dx), Math.abs(dz)) + 0.1, 1.5);
    }

    /** Noktanin [0,b] araligina uzakligi: duvar, kenar gibi yavaslatan her sey bu araliga duser. */
    private static double outside(double d, double b) {
        double lo = Math.min(0, b), hi = Math.max(0, b);
        return d < lo ? lo - d : d > hi ? d - hi : 0;
    }

    private void score(double bx, double by, double bz, double lo, double hi, double accel, double inertia, Mode mode, boolean jumping) {
        if (lo > hi) {
            double t = lo;
            lo = hi;
            hi = t;
        }
        double v = dy < lo ? lo - dy : dy > hi ? dy - hi : 0;
        boolean step = false, crumb = v <= tolV;
        if (v > 1.0E-6 && stepTop && mode != Mode.GLIDE && dy > by - 1.0E-4 && (evalGround || by < 0 && downAny <= 0.001 - by)) {
            v = 0;
            step = true;
        }
        if (v > 1.0E-6 && by < 0 && Math.abs(dy - by) < 1.0E-4) {
            // Basamak denemesi sirasinda destekten cikan oyuncu, tik basinda zemini olsa da serbest duser.
            v = 0;
        }
        v = Math.max(0, v - tolV);
        double ox = outside(dx, bx), oz = outside(dz, bz);
        double dist = Math.sqrt(ox * ox + oz * oz);
        double h = Math.max(0, dist - accel - tolH);
        if (mode == Mode.CLIMB) {
            h = Math.max(h, Math.max(Math.abs(dx), Math.abs(dz)) - 0.1501 - tolH);
        }
        double off = Math.sqrt(h * h + v * v);
        double factor = 1;
        if (mode == Mode.NORMAL || mode == Mode.CLIMB) {
            if (in.useSure) {
                factor *= 0.2;
            }
            if (in.sneakSure) {
                factor *= in.sneakFactor;
            }
        }
        double slowH = factor == 1 ? h : Math.max(0, dist - accel * factor - tolH);
        bestSlow = Math.min(bestSlow, Math.sqrt(slowH * slowH + v * v));
        if (off < best) {
            best = off;
            out.h = h;
            out.v = v;
            out.mode = mode;
            out.expectedY = dy < lo ? lo : dy > hi ? hi : dy;
            out.jumped = jumping;
            out.stepped = step;
            double rx = dx - bx, rz = dz - bz;
            double need = Math.sqrt(rx * rx + rz * rz);
            out.input = accel <= 0 ? 0 : need / accel;
            out.inputAngle = need < 1.0E-3 ? 0 : Math.toDegrees(Math.atan2(-rx, rz));
        }
        if (off > best + 0.003) {
            return;
        }
        keep(off, inertia, by, lo, hi, mode, step);
        if (step && crumb) {
            // Fark yuvarlama hatasi kadar kucuk: basamak degil, duz hareket de olabilir (1.21.9+ hiz paketi yuvarlanir).
            keep(off, inertia, by, lo, hi, mode, false);
        }
    }

    private void keep(double off, double inertia, double by, double lo, double hi, Mode mode, boolean step) {
        if (hypos == MAX_HYPO) {
            compact();
            if (hypos == MAX_HYPO) {
                return;
            }
        }
        hOff[hypos] = off;
        hInertia[hypos] = inertia;
        hFree[hypos] = by;
        hExpect[hypos] = dy < lo ? lo : dy > hi ? hi : dy;
        hMode[hypos] = mode;
        hStep[hypos] = step;
        hypos++;
    }

    private void compact() {
        int n = 0;
        for (int i = 0; i < hypos; i++) {
            if (hOff[i] > best + 0.003) {
                continue;
            }
            boolean same = false;
            for (int j = 0; j < n && !same; j++) {
                same = hMode[j] == hMode[i] && hStep[j] == hStep[i] && Math.abs(hInertia[j] - hInertia[i]) < 1.0E-6
                        && Math.abs(hFree[j] - hFree[i]) < 1.0E-3;
            }
            if (same) {
                continue;
            }
            hOff[n] = hOff[i];
            hInertia[n] = hInertia[i];
            hFree[n] = hFree[i];
            hExpect[n] = hExpect[i];
            hMode[n] = hMode[i];
            hStep[n] = hStep[i];
            n++;
        }
        hypos = n;
    }

    // ------------------------------------------------------------------ geri tepme

    /** Vurusun verdigi hizin gercekten uygulanip uygulanmadigini duvarlari hesaba katarak olcer. */
    private double strictKnock(MoveState s, Knock k, int walls) {
        if (env.stuckMaybe || env.climbMaybe || env.water > -0.03 || env.lava > -0.03 || in.glideMaybe || env.dynamic) {
            return 0;
        }
        double result = Double.MAX_VALUE;
        double fr = env.friction[0];
        for (int i = 0; i < env.frictions; i++) {
            fr = Math.min(fr, env.friction[i]);
        }
        boolean ground = s.ground || s.groundMaybe;
        double accel = ground ? in.walkSpeed * (in.sprintMaybe ? 1.3 : 1) * GROUND_ACCEL / (fr * fr * fr) : 0.026;
        int bases = k.set ? 1 : s.count;
        for (int b = 0; b < bases; b++) {
            double kx = k.set ? k.x : s.vx[b] + k.x, ky = k.set ? k.y : s.vy[b] + k.y, kz = k.set ? k.z : s.vz[b] + k.z;
            double slow = 1;
            for (int a = 0; a <= Math.min(in.attacks, 3); a++) {
                result = Math.min(result, strictOne(kx * slow, clipLow(ky), clipHigh(ky), kz * slow, accel, walls));
                if (ground) {
                    double r = Math.toRadians(s.yaw);
                    for (int j = 0; j < in.jumps.size(); j++) {
                        double p = in.jumps.get(j);
                        double lo = clipLow(p), hi = Math.max(clipHigh(p), clipHigh(Math.max(p, ky)));
                        result = Math.min(result, strictOne(kx * slow, lo, hi, kz * slow, accel, walls));
                        if (in.sprintMaybe) {
                            result = Math.min(result, strictOne(kx * slow - Math.sin(r) * 0.2, lo, hi, kz * slow + Math.cos(r) * 0.2, accel, walls));
                        }
                    }
                }
                slow *= 0.6;
            }
        }
        return result;
    }

    private double strictOne(double kx, double lo, double hi, double kz, double accel, int walls) {
        double a = Math.min(lo, hi), b = Math.max(lo, hi);
        double v = dy < a ? a - dy : dy > b ? dy - b : 0;
        if (stepTop && dy > 0.01) {
            v = 0;
        }
        double rx = dx - kx, rz = dz - kz;
        if (rx < 0 && (walls & 1) != 0 || rx > 0 && (walls & 2) != 0) {
            rx = 0;
        }
        if (rz < 0 && (walls & 4) != 0 || rz > 0 && (walls & 8) != 0) {
            rz = 0;
        }
        if (in.sneakMaybe) {
            // Egilirken kenardan dusmeme hareketi kisaltabilir.
            rx = Math.signum(rx) == -Math.signum(kx) ? 0 : rx;
            rz = Math.signum(rz) == -Math.signum(kz) ? 0 : rz;
        }
        double h = Math.max(0, Math.sqrt(rx * rx + rz * rz) - accel - tolH);
        v = Math.max(0, v - tolV);
        return Math.sqrt(h * h + v * v);
    }

    // ------------------------------------------------------------------ sonraki tik

    private void finish(MoveState s, double nx, double ny, double nz, int walls) {
        compact();
        double hw = in.halfWidth;
        boolean wasGround = s.ground || s.groundMaybe;
        boolean touched = in.glideMaybe && (walls != 0 || env.near((s.x + nx) / 2, Math.min(s.y, ny), (s.z + nz) / 2,
                hw + Math.max(Math.abs(dx), Math.abs(dz)) / 2 + 0.1, in.tallHeight + Math.abs(dy)));
        boolean groundSure = false, groundMaybe = false;
        s.count = 0;
        boolean surfaceEnd = env.topAt(nx, nz, nx, nz, hw, 0.001, ny - 1.0E-4, ny + 1.0E-4);
        for (int i = 0; i < hypos; i++) {
            Mode mode = hMode[i];
            double free = hFree[i];
            // Konum paketi yoksa gercek hareket esigin altinda kalmistir; beklenen degerle devam edilir.
            double my = in.position ? dy : Math.abs(hExpect[i]) < (in.hidden && in.coarse ? 0.064 : 0.032) ? hExpect[i] : 0;
            double mx = dx, mz = dz;
            boolean clippedDown = free < 0 && (hStep[i] || my > free + 1.0E-5 && (my <= -downAny + 1.0E-3 || downAny < 1.0E-3) && downAny + free <= 1.0E-4);
            boolean clippedUp = free > 0 && my < free - 1.0E-5 && upAny < free + 1.0E-4;
            if (hStep[i]) {
                clippedDown = true;
            }
            if (mode == Mode.WATER || mode == Mode.LAVA) {
                fluidNext(s, mx, my, mz, hInertia[i], mode, walls);
                if (my < 0 && Math.abs(my + downAny) < 1.0E-3 || surfaceEnd || my > 0 && Math.abs(my - upAny) < 1.0E-3) {
                    fluidNext(s, mx, 0, mz, hInertia[i], mode, walls);
                }
                if (downAny < 0.1 || surfaceEnd) {
                    groundMaybe = true;
                }
                continue;
            }
            if (mode == Mode.GLIDE) {
                boolean flat = clippedDown || clippedUp;
                s.add(mx, flat ? 0 : my, mz);
                if (flat || touched) {
                    // Hizli ucusta blok kenarina surtme tik icinde baslayip bitebilir: carpan eksenin hizi sifirlanir
                    s.add(mx, 0, mz);
                    s.add(mx, my, mz);
                    s.add(0, my, mz);
                    s.add(mx, my, 0);
                    s.add(0, my, 0);
                    s.add(0, 0, mz);
                    s.add(mx, 0, 0);
                }
                if (clippedDown) {
                    groundMaybe = true;
                }
                // Suzulme bitince normal fizige gecis: bir sonraki tik surtunmesiz devam eder.
                continue;
            }
            if (clippedDown) {
                boolean certain = hStep[i] ? surfaceEnd : downSure - downAny < 1.0E-4 && Math.abs(my + downSure) < (in.position ? in.hidden ? 1.0E-3 : 1.0E-5 : 0.03);
                groundSure |= certain && hOff[i] <= best + 1.0E-4 && !env.dynamic && !(hStep[i] && free >= 0);
                groundMaybe = true;
            }
            if (mode == Mode.STUCK) {
                gravity(s, 0, 0, 0, hInertia[i]);
                continue;
            }
            double sy = clippedDown || clippedUp ? 0 : my;
            next(s, mx, sy, mz, hInertia[i], mode);
            if (touched) {
                next(s, 0, sy, mz, hInertia[i], mode);
                next(s, mx, sy, 0, hInertia[i], mode);
            }
            if (clippedUp && upSure > my + 1.0E-4 || clippedDown && !hStep[i] && downSure > -my + 1.0E-4) {
                // Carptigi varsayilan blok istemcide olmayabilir (patlama, yeni kirilan blok): hizini koruyan ihtimal de surer.
                next(s, mx, my, mz, hInertia[i], mode);
            }
            if (free < 0 && !clippedDown && Math.abs(my - free) < 1.0E-4 && (downAny < -free - 1.0E-4 || wasGround && my > -0.1)) {
                // Basamak denemesiyle destekten cikis: kayan nokta farki istemcide "yere degdi" sayilabilir.
                next(s, mx, 0, mz, hInertia[i], mode);
                groundMaybe = true;
            }
            if (free > 0.3 && !clippedUp && wasGround && Math.abs(my - free) < 1.0E-3 && ledge(s, nx, nz)) {
                // Basamaga surterek ziplama: adim denemesindeki yuvarlama hatasi istemcide "tavana carpti" sayilir
                next(s, mx, 0, mz, hInertia[i], mode);
            }
            if (clippedDown && (env.slime || env.bed)) {
                if (env.slime) {
                    next(s, mx, -free, mz, hInertia[i], mode);
                    next(s, mx * 0.4157, -free, mz * 0.4157, hInertia[i], mode);
                    next(s, mx * 0.4, 0, mz * 0.4, hInertia[i], mode);
                }
                if (env.bed) {
                    next(s, mx, -free * 0.66, mz, hInertia[i], mode);
                }
            }
            if (env.honey && !clippedDown) {
                next(s, mx, -0.05, mz, hInertia[i], mode);
            }
            if (clippedDown && !in.position) {
                next(s, mx, 0, mz, hInertia[i], mode);
            }
        }
        if (s.count == 0) {
            next(s, dx, dy, dz, 0.91, Mode.NORMAL);
        }
        // Suzulme bitmis de olabilir surmus de: zemin surtunmesi kesin sayilmaz
        // Merdivende egilen oyuncunun dikey hizi sifirdir: zemine degse de istemci yerde sayilmaz
        s.ground = groundSure && !in.glideMaybe && in.levitation.isEmpty() && !env.climbMaybe && !(groundMaybe && multiGround());
        s.groundMaybe = groundSure || groundMaybe || out.groundPossible && dy <= 0.001 && env.dynamic;
        if (in.coarse && (in.hidden || !in.position) && (env.floorBelow(nx, ny, nz, hw, 0.03, false) < 0.035
                || env.topAt(nx, nz, nx, nz, hw, 0.03, ny - 0.035, ny + 0.035))) {
            s.groundMaybe = true;
        }
        if (in.sneakMaybe && (wasGround || s.groundMaybe) && env.edgeNear(nx, ny, nz, hw, in.stepHeight)) {
            // Kenarda egilirken konum kisalir ama hiz korunur.
            s.carry = Math.max(s.carry, out.speed() < speedBefore * 0.6 ? Math.max(speedBefore, in.walkSpeed * 0.5) : in.walkSpeed * 0.5);
            if (out.knocksUsed > 0) {
                s.carry = Math.max(s.carry, pushed);
            }
            s.carryTicks = 3;
        }
        s.pend = in.position || !in.coarse ? 0 : Math.max(-0.032, Math.min(0.032, s.pend + out.expectedY));
        s.x = nx;
        s.y = ny;
        s.z = nz;
    }

    /** Hem yere degen hem havada kalan adaylar esit derecede olasiysa zemin kesin degildir. */
    private boolean multiGround() {
        boolean down = false, air = false;
        for (int i = 0; i < hypos; i++) {
            if (hOff[i] > best + 5.0E-4) {
                continue;
            }
            if (hFree[i] > -1.0E-9) {
                air = true;
            } else {
                down = true;
            }
        }
        return down && air;
    }

    private void next(MoveState s, double x, double y, double z, double inertia, Mode mode) {
        gravity(s, x, y, z, inertia);
        if (env.slowFloor) {
            gravity(s, x * 0.4, y, z * 0.4, inertia);
        }
        if (mode == Mode.CLIMB || env.climbEnd) {
            gravity(s, x, 0.2, z, inertia);
        }
    }

    private void gravity(MoveState s, double x, double y, double z, double inertia) {
        boolean plain = in.levitation.isEmpty();
        for (int i = 0; i < in.levitation.size(); i++) {
            int l = in.levitation.get(i);
            if (l == 0) {
                plain = true;
            } else {
                s.add(x * inertia, (y + (0.05 * l - y) * 0.2) * 0.98, z * inertia);
            }
        }
        if (plain) {
            // Yavas dusus surume gore tikin basindaki ya da sonundaki hiza bakar; tirmanma ve carpma ikisini ayirir
            s.add(x * inertia, (y - in.gravity) * 0.98, z * inertia);
            if (in.slowFallMaybe) {
                s.add(x * inertia, (y - 0.01) * 0.98, z * inertia);
            }
        }
    }

    private void fluidNext(MoveState s, double x, double y, double z, double inertia, Mode mode, int walls) {
        double keep = mode == Mode.WATER ? 0.8 : 0.5;
        double sink = mode == Mode.WATER ? 0.005 : 0.02;
        s.add(x * inertia, y * keep - sink, z * inertia);
        if (in.slowFallMaybe) {
            s.add(x * inertia, y * keep - sink / 8, z * inertia);
        }
        if (mode == Mode.WATER) {
            if (in.sprintMaybe) {
                s.add(x * 0.8, y * keep - sink, z * 0.8);
                s.add(x * inertia, y * keep, z * inertia);
            }
        } else {
            s.add(x * 0.5, y * 0.8 - 0.025, z * 0.5);
            s.add(x * 0.5, y * 0.8 - 0.02, z * 0.5);
        }
        if (hopWall) {
            s.add(x * inertia, 0.3, z * inertia);
        }
        if (env.bubble) {
            s.add(x * inertia, Math.min(1.8, y + 0.1) * keep, z * inertia);
        }
    }
}
