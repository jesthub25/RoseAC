package org.jestron.roseac.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * Iki oyuncunun yakin dovusu. Nisan alan ya gercekci bir insandir (gorme-el gecikmesi, hiz tahmini, el gurultusu, ani
 * duzeltme, fare adimi) ya da hedefin yerini dogrudan okuyan bir hile. Hedefin yeri sunucudan istemciye gecikme ve
 * dalgalanmayla gider, istemci onu 3 tikte kaydirir; denetleyen taraf {@link Tracked} ile ayni yeri kestirir.
 */
final class Duelist {

    enum Hand { INSAN, KUSURSUZ_INSAN, RITIM_TUTAN, KILLAURA, KILLAURA_YUMUSAK, KILLAURA_GURULTULU, ASSIST, ASSIST_HAFIF, ANI_DONEN }

    interface Tick {
        void at(int tick, double x, double y, double z, float yaw, float pitch, Tracked target, int acked, boolean attack);
    }

    private static final int SUB = 5;

    private final Random r;
    final Hand hand;
    private final int ping;
    private final double jitter;
    private final double delay, gain, noise, predict, step;
    private final double assist;
    double splitAcks;

    private double x, z, vx, vz, tx = 0, tz = 3, tvx, tvz, ty, tvy;
    private double yaw, pitch;
    private double ou, ouP;
    private int strafe = 1, own = 1, strafeLeft = 10, ownLeft = 15, rhythm;
    private double remYaw, remPitch;
    private double flickLeft, flickSize;

    // Istemcinin gordugu hedef
    private double cx, cz, cy, goalX, goalZ, goalY;
    private int steps;
    /** Tikin basinda (vurus aninda) istemcinin ekranindaki hedef. */
    double[] shown = new double[3];
    private final Deque<double[]> wire = new ArrayDeque<>();
    /** Alt tik cozunurlugunde gecmis: ideal aci (hedefin payi), kendi hareketinin payi haric. */
    private final List<double[]> seen = new ArrayList<>();

    Duelist(long seed, Hand hand) {
        r = new Random(seed);
        this.hand = hand;
        ping = r.nextInt(6);
        jitter = r.nextInt(3) == 0 ? 0.25 : 0.05;
        boolean best = hand == Hand.KUSURSUZ_INSAN || hand == Hand.RITIM_TUTAN;
        delay = best ? 2.2 + r.nextDouble() * 0.6 : 2.6 + r.nextDouble() * 3;
        gain = best ? 0.5 : 0.12 + r.nextDouble() * 0.3;
        noise = best ? 0.25 : 0.5 + r.nextDouble() * 1.2;
        predict = best ? 1 : r.nextDouble();
        double s = 0.1 + r.nextDouble() * 0.7, f = s * 0.6 + 0.2;
        step = f * f * f * 8 * 0.15;
        assist = hand == Hand.ASSIST ? 0.35 + r.nextDouble() * 0.3 : 0.12 + r.nextDouble() * 0.13;
        rhythm = 6 + r.nextInt(8);
    }

    private double ideal() {
        return AimTrack.angle(x, z, cx, cz);
    }

    void run(int ticks, Tick out) {
        Tracked t = new Tracked();
        t.absolute(tx, 0, tz, 0);
        cx = goalX = tx;
        cz = goalZ = tz;
        yaw = ideal();
        double pendingX = tx, pendingZ = tz, pendingY = 0;
        int acked = 0, lateAck = 0, nextAttack = 8;
        for (int c = 0; c < ticks; c++) {
            // Sunucu: hedef hareket eder, yeri yola cikar
            moveTarget();
            if (Math.abs(tx - pendingX) + Math.abs(tz - pendingZ) + Math.abs(ty - pendingY) > 1.0E-4) {
                t.absolute(tx, ty, tz, c);
                pendingX = tx;
                pendingZ = tz;
                pendingY = ty;
                wire.add(new double[]{c + ping + (r.nextDouble() < jitter ? r.nextInt(3) : 0), tx, tz, ty, c});
            } else {
                wire.add(new double[]{c + ping, Double.NaN, 0, 0, c});
            }
            // Istemci: gelen paketler, sonra kayma
            while (!wire.isEmpty() && wire.peek()[0] <= c) {
                double[] p = wire.poll();
                if (!Double.isNaN(p[1])) {
                    goalX = p[1];
                    goalZ = p[2];
                    goalY = p[3];
                    steps = 3;
                }
                lateAck = (int) p[4] + 1;
            }
            // Onaylar sirayla gelir; yalnizca en son konumun ardindaki islem bir sonraki tike kalabilir
            acked = Math.max(acked, r.nextDouble() < splitAcks ? lateAck - 1 : lateAck);
            double ox = cx, oz = cz, oldY = cy;
            // Hile tikin basinda, hedefin son gorunen yerine bakar
            double bx = cx, bz = cz, by = cy;
            shown = new double[]{cx, cy, cz};
            if (steps > 0) {
                cx += (goalX - cx) / steps;
                cz += (goalZ - cz) / steps;
                cy += (goalY - cy) / steps;
                steps--;
            }
            double ownTurn = AimTrack.wrap(AimTrack.angle(x + vx, z + vz, ox, oz) - AimTrack.angle(x, z, ox, oz));
            for (int k = 1; k <= SUB; k++) {
                double f = k / (double) SUB;
                seen.add(new double[]{ox + (cx - ox) * f, oz + (cz - oz) * f, oldY + (cy - oldY) * f});
            }
            float sentYaw, sentPitch;
            aim(bx, bz, by, ownTurn);
            sentYaw = (float) yaw;
            sentPitch = (float) pitch;
            boolean attack = --nextAttack <= 0 && Math.abs(AimTrack.wrap(yaw - ideal())) < 12;
            if (attack) {
                nextAttack = 11 + r.nextInt(5);
                // Vurulan hedef savrulur
                double a = Math.toRadians(yaw);
                tvx = -Math.sin(a) * 0.35;
                tvz = Math.cos(a) * 0.35;
                tvy = 0.36;
            }
            moveSelf();
            out.at(c, x, 0, z, sentYaw, sentPitch, t, acked, attack);
        }
    }

    private void moveTarget() {
        if (--strafeLeft <= 0) {
            strafe = -strafe;
            strafeLeft = hand == Hand.RITIM_TUTAN ? rhythm + (r.nextInt(4) == 0 ? r.nextInt(3) - 1 : 0) : 5 + r.nextInt(18);
        }
        double a = Math.toRadians(AimTrack.angle(x, z, tx, tz)), px = Math.cos(a), pz = Math.sin(a);
        double dist = Math.hypot(tx - x, tz - z), in = dist > 3 ? -1 : dist < 2 ? 0.6 : -0.2;
        double wx = px * strafe - Math.sin(a) * in, wz = pz * strafe + Math.cos(a) * in, l = Math.hypot(wx, wz);
        boolean ground = ty <= 0;
        double accel = ground ? 0.13 : 0.026;
        tvx += wx / l * accel;
        tvz += wz / l * accel;
        tx += tvx;
        tz += tvz;
        ty = Math.max(0, ty + tvy);
        tvx *= ground ? 0.546 : 0.91;
        tvz *= ground ? 0.546 : 0.91;
        if (ty <= 0) {
            tvy = r.nextInt(25) == 0 ? 0.42 : 0;
        } else {
            tvy = (tvy - 0.08) * 0.98;
        }
    }

    private void moveSelf() {
        x += vx;
        z += vz;
        if (--ownLeft <= 0) {
            own = r.nextInt(3) - 1;
            ownLeft = 6 + r.nextInt(25);
        }
        double a = Math.toRadians(yaw), dist = Math.hypot(cx - x, cz - z), in = dist > 2.7 ? 1 : dist < 1.8 ? -0.5 : 0;
        vx = vx * 0.546 + (Math.cos(a) * own - Math.sin(a) * in) * 0.1;
        vz = vz * 0.546 + (Math.sin(a) * own + Math.cos(a) * in) * 0.1;
    }

    private double[] past(double ticksAgo) {
        double i = seen.size() - 1 - ticksAgo * SUB;
        int a = (int) Math.max(0, Math.floor(i));
        return seen.get(Math.min(a, seen.size() - 1));
    }

    private void aim(double bx, double bz, double by, double ownTurn) {
        double error = AimTrack.wrap(AimTrack.angle(x, z, bx, bz) - yaw);
        double flat = Math.max(0.5, Math.hypot(bx - x, bz - z)), errorP = Math.toDegrees(-Math.atan2(by + 1.2 - 1.62, flat)) - pitch;
        switch (hand) {
            case KILLAURA:
                turn(error, errorP);
                return;
            case KILLAURA_YUMUSAK:
                turn(error * 0.6, errorP * 0.6);
                return;
            case KILLAURA_GURULTULU:
                turn(error * (0.6 + r.nextDouble() * 0.35) + r.nextGaussian() * 1.2, errorP * 0.6 + r.nextGaussian());
                return;
            default:
                break;
        }
        // Insan: gordugu goruntu delay tik eski; hiz tahminiyle ileri tasir, kendi hareketini onceden bilir
        double[] p = past(delay), q = past(delay + 1.5);
        double was = AimTrack.angle(x, z, p[0], p[1]), rate = AimTrack.wrap(was - AimTrack.angle(x, z, q[0], q[1])) / 1.5;
        double aimAt = was + rate * delay * predict;
        double e = AimTrack.wrap(aimAt - yaw);
        ou = ou * 0.7 + r.nextGaussian() * noise;
        ouP = ouP * 0.7 + r.nextGaussian() * noise * 0.6;
        double move = ownTurn + rate * (0.4 + 0.6 * predict) + e * gain + ou * (0.4 + Math.min(2, Math.abs(rate) * 0.25));
        if (flickLeft > 0) {
            move += flickSize / 3;
            flickLeft--;
        } else if (Math.abs(e) > 14 && r.nextInt(3) == 0) {
            flickLeft = 3;
            flickSize = e * (0.7 + r.nextDouble() * 0.45);
        }
        double ap = Math.toDegrees(-Math.atan2(p[2] + 1.3 - 1.62, flat)) - pitch;
        double moveP = ap * gain * 0.6 + ouP * 0.5;
        if (hand == Hand.ASSIST || hand == Hand.ASSIST_HAFIF) {
            double left = AimTrack.wrap(error - move);
            move += left * assist;
        }
        if (hand == Hand.ANI_DONEN && r.nextInt(30) == 0) {
            move += r.nextBoolean() ? 70 : -70;
        }
        turn(move, moveP);
    }

    /** Fare yalnizca adimin kati kadar doner; artani bir sonrakine kalir. */
    private void turn(double dy, double dp) {
        remYaw += dy;
        remPitch += dp;
        double a = Math.rint(remYaw / step) * step, b = Math.rint(remPitch / step) * step;
        remYaw -= a;
        remPitch -= b;
        yaw += a;
        pitch = Math.max(-90, Math.min(90, pitch + b));
    }
}
