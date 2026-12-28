package org.jestron.roseac.data;

import org.bukkit.inventory.ItemStack;
import org.bukkit.Material;
import org.bukkit.Location;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.net.Pkt;
import org.jestron.roseac.physics.Knock;
import org.jestron.roseac.physics.MoveInput;
import org.jestron.roseac.physics.MoveResult;
import org.jestron.roseac.physics.MoveResult.Mode;
import org.jestron.roseac.physics.MovementEngine;
import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Traits;

import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Hareket paketlerini fizik motorundan gecirir ve hareket kontrollerini yurutur. */
public final class Movement {

    private static final long TICK = 50_000_000L;
    /** -Droseac.iz=OyuncuAdi: o oyuncu isaretlenince son hareketlerini konsola yazar (gelistirme). */
    private static final List<String> TRACE = Arrays.asList(System.getProperty("roseac.iz", "").split(","));

    private final PlayerData d;
    private final ArrayDeque<Object[]> ring;
    private int dumpIn;
    private final MovementEngine engine = new MovementEngine();
    private final MoveInput in = new MoveInput();
    public final List<Knock> knocks = new ArrayList<>();
    public MoveResult last = new MoveResult();

    // Isinlanma
    private int waitingTeleports = 1;
    private int teleportTick;
    private final int[] skipped = new int[4];
    private boolean teleportNext;
    /** Son isinlanmadan once yollanan olcum paketi. */
    private int teleportSeq;
    private boolean ownTeleport;
    /** Isinlanmadan hemen sonraki tiklerde genis tolerans (muafiyet degil: surekli isinlanmayla kacilamaz). */
    private int softTicks;
    private int ownTeleportTick;
    /** Uzaga isinlanan istemcinin varistaki zemini yuklemesi icin son tik; ayagi yere deyince 0. */
    private int arriving;
    private double sinkBuffer;
    private double phaseBuffer;
    private int healed = -100;

    // Paket akisi
    private long lastMove;
    private long lastArrival;
    private boolean lastPosition = true;
    private int packetsSinceAck;
    private int emptyAcks;
    private long emptyAckStart;
    private double blinkBuffer;

    // Birikimler
    private double advantage;
    private double slowUse;
    private double slowSneak;
    private double spoofBuffer;
    private double sprintBuffer;
    private int silentGround;
    private double fall;
    private int groundTicks;
    private int airTicks;
    private double velocityBuffer;
    private int glideRequest = -100;
    /** Sunucu acilisi iptal ederse istemci cevap gelene kadar suzulur. */
    private int glideUntil = -100;
    private double speedBefore;
    private long firstSinceAck;
    private boolean claimedGround = true;
    private int idle;

    // Zamanlayici
    private long balance;
    private long clockNow;
    private long clockMove;
    private long clockBefore;
    private boolean movedSinceAck;
    private double timerBuffer;

    // Arac
    private double vx, vy, vz;
    private boolean vehicleKnown;
    private int vehicleAir;
    private double vehicleBuffer;
    private double vehicleSpeedBuffer;

    Movement(PlayerData d) {
        this.d = d;
        ring = TRACE.contains(d.name) ? new ArrayDeque<>() : null;
        long now = System.nanoTime();
        balance = now - 5_000_000_000L;
        clockNow = clockMove = clockBefore = now;
    }

    /** Gelistirme: hareketler neden yargilanmadi. Okununca sifirlanir; iz kapaliysa null. */
    public String debug() {
        if (ring == null) {
            return null;
        }
        String s = "iz durum: isinlanma=" + skipped[0] + " muaf=" + skipped[1] + " atlandi=" + skipped[2] + " denetlendi=" + skipped[3]
                + " birikim=" + String.format(Locale.ROOT, "%.3f", advantage) + " bekleyen=" + waitingTeleports + " mod=" + last.mode;
        Arrays.fill(skipped, 0);
        if (advantage > 0.05) {
            // Birikmis ama isaretlenmemis sapma
            dump(70);
        }
        return s;
    }

    void reset() {
        advantage = 0;
        slowUse = 0;
        slowSneak = 0;
        spoofBuffer = 0;
        fall = 0;
        knocks.clear();
        groundTicks = 0;
    }

    // ------------------------------------------------------------------ isinlanma

    void onTeleport(Pkt p) {
        waitingTeleports++;
        teleportTick = d.serverTick;
        teleportSeq = p.sent;
        ownTeleport = false;
        knocks.clear();
    }

    void onTeleportAck() {
        if (waitingTeleports > 0) {
            waitingTeleports--;
            teleportNext = true;
        }
    }

    /** Gonderilmis bir isinlanmanin onayi bekleniyor; bu sirada sunucu zaten hareketi dinlemez. */
    boolean awaiting() {
        return waitingTeleports > 0;
    }

    /** Oyuncu yeni bir yere geldi; istemcisi oradaki bloklari daha bilmiyor. */
    void arrived() {
        arriving = d.serverTick + 200 + d.ping() / 50;
    }

    private boolean arriving() {
        return arriving != 0 && d.serverTick <= arriving;
    }

    void expectOwnTeleport() {
        ownTeleport = true;
        ownTeleportTick = d.serverTick;
    }

    void onGlideRequest() {
        glideRequest = d.clientTick;
        ItemStack chest = d.player.getInventory().getChestplate();
        glideUntil = glideRequest + 4 + (chest != null && chest.getType() == Material.ELYTRA ? Math.min(20, d.ping() / 50 + 4) : 0);
    }

    void serverTick() {
        if (waitingTeleports > 0 && d.serverTick - teleportTick > 100 + d.ping() / 50) {
            waitingTeleports = 0;
        }
        if (ownTeleport && d.serverTick - ownTeleportTick > 10) {
            ownTeleport = false;
        }
        if (d.frozen && d.frozenAt != null && d.frozenAt.getWorld() == d.player.getWorld()
                && d.frozenAt.distanceSquared(d.player.getLocation()) > 0.05) {
            Location f = d.frozenAt.clone();
            f.setYaw(d.player.getLocation().getYaw());
            f.setPitch(d.player.getLocation().getPitch());
            expectOwnTeleport();
            Compat.teleport(d.player, f);
        }
    }

    // ------------------------------------------------------------------ islem onayi

    void onAck(Pkt p) {
        clockNow = p.clock;
        if (movedSinceAck) {
            clockBefore = clockMove;
            clockMove = clockNow;
            movedSinceAck = false;
        }
        if (p.guessed) {
            // Onay gercek degil: susma ve geri tepme olculeri bununla kiyaslanamaz.
            for (Knock k : knocks) {
                k.possible |= d.acked >= k.before;
                k.certain |= d.acked >= k.after;
            }
            packetsSinceAck = 0;
            emptyAcks = 0;
            return;
        }
        if (waitingTeleports > 0 && d.acked >= teleportSeq + 2) {
            // Istemci isinlanmadan sonraki olcume cevap verdi: isinlanmayi coktan isledi, onayi yolda kaybolmus
            // (ViaRewind ust uste gelen isinlanmalardan yalniz birini onaylar). Beklemek denetimi durdururdu.
            waitingTeleports = 0;
            teleportNext = true;
        }
        for (Knock k : knocks) {
            k.possible |= d.acked >= k.before;
            k.certain |= d.acked >= k.after;
            if (k.certain && !k.measured) {
                k.silent++;
            }
        }
        silentKnock();
        // Blink: onaylar duzenli gelirken hareketin durmasi
        if (packetsSinceAck == 0) {
            if (emptyAcks == 0) {
                emptyAckStart = p.time;
            }
            emptyAcks++;
        } else {
            emptyAcks = 0;
        }
        packetsSinceAck = 0;
        if (emptyAcks >= 10 && emptyAcks % 10 == 0 && p.time - emptyAckStart > emptyAcks * 35_000_000L && floating()) {
            // Dusen vanilla istemci her tik konum gonderir; havada susmak asili kalmaktir.
            if (d.flag(CheckType.FLY_A, 1.5, "havada hareketsiz: " + (p.time - emptyAckStart) / 1_000_000L + " ms")) {
                d.setback();
            }
        }
    }

    private boolean floating() {
        return airTicks > 0 && !d.move.groundMaybe && last.mode == Mode.NORMAL && last.floor > 0.05 && !last.webNear && !last.waterNear
                && !last.nearDynamic && !last.honeyNear && d.levitation.max() == 0 && d.slowFalling.max() == 0 && waitingTeleports == 0 && !ownTeleport
                && !arriving() && !d.isExempt() && !d.bypassed() && !d.inVehicle && !d.player.isDead() && d.gliding.max() == 0 && !excused(last);
    }

    /** Geri tepme kesin ulastigi halde hic kipirdamayan oyuncu. */
    private void silentKnock() {
        if (knocks.isEmpty()) {
            return;
        }
        Knock k = knocks.get(0);
        if (k.silent < 8) {
            return;
        }
        knocks.remove(0);
        boolean free = last.mode == Mode.NORMAL && !last.webNear && !last.waterNear && !last.nearDynamic && !last.nearWall;
        if (!k.required || !k.set || k.horizontal() < 0.15 || !free || d.isExempt() || d.bypassed() || d.inVehicle
                || d.player.isDead() || waitingTeleports > 0 || excused(last)) {
            return;
        }
        velocityBuffer++;
        CheckConfig c = d.config(CheckType.VELOCITY_A);
        if (velocityBuffer >= c.pick(4, 2.5, 1.5)) {
            velocityBuffer *= 0.7;
            d.flag(CheckType.VELOCITY_A, 1, String.format(Locale.ROOT, "alinan=%%0 beklenen=(%.2f %.2f %.2f)", k.x, k.y, k.z));
        }
    }

    void onVelocity(Pkt p, boolean set) {
        if (knocks.size() > 12) {
            knocks.remove(0);
        }
        knocks.add(new Knock(p.x, p.y, p.z, set, p.sent, p.sent + 1, true));
    }

    /** Istemci tarafinda olusan ama paketi olmayan itme (olta). */
    public void addOptional(double x, double y, double z) {
        knocks.add(new Knock(x, y, z, false, d.net.acked, d.net.sent + 12, false));
        knocks.get(knocks.size() - 1).possible = true;
    }

    // ------------------------------------------------------------------ hareket

    void onMove(Pkt p) {
        if (teleportNext && p.hasPos) {
            teleportNext = false;
            double gx = p.x - d.move.x, gy = p.y - d.move.y, gz = p.z - d.move.z;
            if (gx * gx + gy * gy + gz * gz > 256) {
                arrived();
                d.safe = new Location(d.player.getWorld(), p.x, p.y, p.z);
            }
            // Sunucunun kendi koydugu yer: geri cekilecekse oyuncu buradan geriye gitmez
            d.lastGood = new Location(d.player.getWorld(), p.x, p.y, p.z);
            d.move.teleport(p.x, p.y, p.z);
            rotate(p);
            advantage = Math.min(advantage, 0.1);
            airTicks = 0;
            groundTicks = 0;
            fall = 0;
            softTicks = 2;
            lastPosition = true;
            lastMove = p.time;
            return;
        }
        if (p.hasPos && p.hasRot && d.protocol >= 755 && p.x == d.move.x && p.y == d.move.y && p.z == d.move.z) {
            // 1.17+ istemci sag tikta ayni konumu bir kez daha gonderir; tik degildir.
            d.building.extraLook(p.yaw, p.pitch);
            return;
        }
        idle = p.hasPos || p.hasRot ? 0 : idle + 1;
        if (idle == 40 && !d.legacy && Compat.versionHidden()) {
            // Dururken her tik paket gonderen tek istemci 1.8'dir; vekil arkasinda surum baska turlu ogrenilemez.
            d.client(47);
        }
        d.clientTick++;
        if (++packetsSinceAck == 1) {
            firstSinceAck = p.time;
        }
        movedSinceAck = true;
        boolean blink = p.hasPos && blink(p);
        boolean fast = timer(p);
        double nx = p.hasPos ? p.x : d.move.x, ny = p.hasPos ? p.y : d.move.y, nz = p.hasPos ? p.z : d.move.z;
        boolean gap = p.time - lastMove > 75_000_000L;
        for (Tracked t : d.tracked.values()) {
            t.moved(d.acked, p.time, nx, nz);
        }
        d.combat.beforeMove(p);
        d.building.beforeMove(p);
        rotate(p);
        lastArrival = p.time;
        if (waitingTeleports > 0 || ownTeleport) {
            if (ring != null) {
                skipped[0]++;
            }
            d.misc.skipMove();
            follow(nx, ny, nz, p);
            return;
        }
        if (d.consumeExempt() || d.bypassed() || d.inVehicle || d.player.isDead()) {
            if (ring != null) {
                skipped[1]++;
            }
            d.misc.skipMove();
            follow(nx, ny, nz, p);
            if (d.player.isOnGround()) {
                remember(nx, ny, nz);
            }
            return;
        }
        build(p, gap);
        speedBefore = d.move.speed();
        MoveResult r = engine.move(d.move, in, d.view, nx, ny, nz, knocks);
        last = r;
        if (ring != null) {
            skipped[r.skipped ? 2 : 3]++;
            trace(p, r);
        }
        lastPosition = p.hasPos;
        lastMove = p.time;
        if (r.skipped) {
            d.misc.skipMove();
            advantage = 0;
            knocks.clear();
            return;
        }
        if (arriving()) {
            if (p.ground && r.groundPossible && r.total() < 0.004) {
                arriving = 0;
            } else if (r.dy < 0 && r.h < 0.1 && (r.phased || r.v > 0.004)) {
                // Zemini daha yuklenmemis istemci oldugu yerde asagi suzulur; duzeltmeyi sunucu zaten yapar
                d.misc.skipMove();
                follow(nx, ny, nz, p);
                return;
            }
        }
        if (r.sunk && !r.nearDynamic) {
            sink(r, nx, ny, nz);
            return;
        }
        sinkBuffer = Math.max(0, sinkBuffer - 0.02);
        phaseBuffer = Math.max(0, phaseBuffer - 0.01);
        boolean caught = false;
        velocity(r);
        caught |= simulate(r);
        caught |= slow(r);
        caught |= ground(r, p, nx, ny, nz);
        caught |= sprint(r);
        if (r.phased) {
            caught |= phase(r);
        }
        d.misc.afterMove(r, p);
        if (fast || blink) {
            caught = true;
        }
        if (caught) {
            d.setback(in.glideMaybe || r.h > r.v && airTicks < 14);
        } else if (r.total() < 0.01) {
            d.lastGood = new Location(d.player.getWorld(), nx, ny, nz);
            if (d.move.ground && r.floor < 0.01 && !r.nearDynamic && advantage < 0.05 && groundTicks > 1) {
                d.safe = d.lastGood;
            }
        }
    }

    /** Son hareketler bellekte tutulur, yalnizca bir isaretten sonra yazilir (gelistirme). */
    private void trace(Pkt p, MoveResult r) {
        Knock k = knocks.isEmpty() ? null : knocks.get(0);
        ring.add(new Object[]{d.clientTick, d.move.x, d.move.y, d.move.z, p.hasPos ? "K" : "-", p.hasRot ? "B" : "-", p.ground ? "Y" : "-", r.dx, r.dy, r.dz,
                r.h, r.v, r.expectedY, r.mode, r.wasGround, Math.min(99, r.floorEnd), r.knocksUsed, knocks.size(),
                k == null ? "" : k.x + " " + k.y + " " + k.z + " olasi=" + k.possible + " kesin=" + k.certain});
        if (ring.size() > 70) {
            ring.poll();
        }
        if (dumpIn > 0 && --dumpIn == 0) {
            dump(16);
        }
    }

    /** Hata ayiklamada her geri cekmenin nedeni gorunsun. */
    void pulled() {
        if (ring != null) {
            d.plugin.getLogger().info(String.format(Locale.ROOT, "iz geri cekme %s mod=%s icinde=%s batti=%s sapma=%.3f/%.3f d=(%.3f %.3f %.3f) suzulme=%s", d.name, last.mode, last.phased, last.sunk,
                    last.h, last.v, last.dx, last.dy, last.dz, in.glideMaybe));
            flagged();
        }
    }

    private void dump(int count) {
        while (ring.size() > count) {
            ring.poll();
        }
        for (Object[] o : ring) {
            d.plugin.getLogger().info(String.format(Locale.ROOT, "iz %d %.3f %.3f %.3f %s%s%s d=(%.4f %.4f %.4f) yatay=%.4f dikey=%.4f bek=%.4f mod=%s "
                    + "yerdeydi=%s zemin=%.3f itme=%d/%d %s", o));
        }
        ring.clear();
    }

    void flagged() {
        if (ring != null && dumpIn == 0) {
            dumpIn = 5;
        }
    }

    private void remember(double x, double y, double z) {
        d.safe = new Location(d.player.getWorld(), x, y, z);
        d.lastGood = d.safe;
    }

    private void rotate(Pkt p) {
        d.move.lastYaw = d.move.yaw;
        d.move.lastPitch = d.move.pitch;
        if (p.hasRot) {
            d.move.yaw = p.yaw;
            d.move.pitch = p.pitch;
        }
    }

    private void follow(double x, double y, double z, Pkt p) {
        d.move.follow(x, y, z);
        lastPosition = p.hasPos;
        lastMove = p.time;
        advantage = 0;
        fall = 0;
        airTicks = 0;
        groundTicks = 0;
        for (Iterator<Knock> it = knocks.iterator(); it.hasNext(); ) {
            if (it.next().certain) {
                it.remove();
            }
        }
    }

    private void build(Pkt p, boolean gap) {
        int t = d.clientTick;
        in.reset();
        in.position = p.hasPos;
        in.coarse = d.coarse;
        in.protocol = d.protocol;
        in.weaving = d.weaving.max() > 0;
        in.hidden = !lastPosition || gap;
        in.walkSpeed = d.walkSpeed.max();
        in.sprintMaybe = d.sprinting || t - d.sprintOff <= 3 || d.serverSprint.max() > 0;
        in.walkMaybe = !d.sprinting || t - d.sprintOn <= 3;
        in.sneakMaybe = d.sneaking || t - d.sneakOff <= 3;
        in.sneakSure = d.sneaking && t - d.sneakOn > 4 && d.sneakSpeed.steady() && !last.waterNear;
        in.sneakFactor = d.sneakSpeed.max();
        for (int i = 0; i < d.jumpAmplifier.size(); i++) {
            double boost = d.jumpAmplifier.get(i) * (double) 0.1f;
            in.jumps.add(d.jumpPower.now() + boost);
            if (!d.jumpPower.steady()) {
                in.jumps.add(d.jumpPower.max() + boost);
                in.jumps.add(d.jumpPower.min() + boost);
            }
        }
        in.gravity = d.gravity.now();
        if (!d.gravity.steady()) {
            in.extraV += Math.abs(d.gravity.max() - d.gravity.min());
        }
        in.slowFallMaybe = d.slowFalling.max() > 0;
        in.slowFallSure = d.slowFalling.min() > 0 && d.protocol >= 393;
        if (d.levitation.max() > 0) {
            for (int i = 0; i < d.levitation.size(); i++) {
                in.levitation.add((int) d.levitation.get(i));
            }
            if (d.legacy) {
                in.levitation.add(0);
            }
        }
        in.dolphin = d.dolphin.max() > 0;
        in.depthStrider = d.strider.max();
        in.stepHeight = d.step.max();
        in.useSure = d.handSlows && d.handRaised > 6 + d.ping() / 50 && d.misc.holdingUse() && !d.legacy;
        in.glideMaybe = d.gliding.max() > 0 || t <= glideUntil;
        in.glideSure = d.gliding.min() > 0 && t - glideRequest > 4 && !last.waterNear;
        in.rockets = in.glideMaybe ? d.rockets() : 0;
        in.attacks = d.combat.attacksThisTick();
        in.halfWidth = d.width / 2;
        double tall = d.height.max(), low = d.height.min();
        if (in.sneakMaybe) {
            low = Math.min(low, 1.5);
        }
        if (last.waterNear || in.glideMaybe) {
            low = Math.min(low, 0.6);
        }
        if (low < 1.75) {
            tall = Math.max(tall, Math.abs(d.width - 0.6) < 0.01 ? 1.8 : tall);
        }
        in.tallHeight = tall;
        in.lowHeight = low;
        if (d.legacy) {
            // 1.8 kucuk hizlari 0.005'te keser (sonrakiler 0.003); su, ag ve merdivende hesabi da yer yer farkli
            boolean plain = last.mode == Mode.NORMAL && !last.waterNear && !last.webNear && !last.honeyNear && !last.nearDynamic;
            in.extraH += plain ? 0.006 : 0.03;
            in.extraV += plain ? 0.006 : 0.03;
        }
        if (softTicks > 0) {
            softTicks--;
            in.extraH += 0.06;
            in.extraV += 0.1;
        }
        d.copyUncertain(in.uncertain);
    }

    // ------------------------------------------------------------------ simulasyon sonucu

    /** Ucuz kontroller sapma gosterdiginde bakilan pahali istisnalar. */
    private boolean excused(MoveResult r) {
        double x = d.move.x, y = d.move.y, z = d.move.z;
        WorldBorder b = d.player.getWorld().getWorldBorder();
        double half = b.getSize() / 2;
        if (half < 2.9E7) {
            double ex = half - Math.abs(x - b.getCenter().getX()), ez = half - Math.abs(z - b.getCenter().getZ());
            if (Math.min(ex, ez) < 2) {
                return true;
            }
        }
        BoundingBox box = new BoundingBox(x - 1.4, y - 1.4, z - 1.4, x + 1.4, y + 2.6, z + 1.4);
        Collection<Entity> near = d.player.getWorld().getNearbyEntities(box);
        int push = 0;
        for (Entity e : near) {
            if (e == d.player) {
                continue;
            }
            String type = e.getType().name();
            if (type.contains("BOAT") || type.contains("RAFT") || type.equals("SHULKER") || type.contains("GHAST") || type.contains("MINECART")) {
                return true;
            }
            if (e instanceof LivingEntity && !type.equals("ARMOR_STAND")) {
                push++;
            }
        }
        if (push > 0) {
            double slack = Math.min(0.3, 0.08 * push);
            r.h = Math.max(0, r.h - slack);
        }
        return d.plugin.world().pistonNear(d.player.getWorld(), x, y, z);
    }

    private boolean simulate(MoveResult r) {
        if (r.total() > 0.004 && excused(r)) {
            r.h = 0;
            r.v = 0;
        }
        double off = r.total();
        if (off < 0.004) {
            advantage = Math.max(0, advantage * 0.985 - 0.0005);
            return false;
        }
        CheckType type = classify(r);
        CheckConfig c = d.config(type);
        advantage += off;
        double instant = c.pick(0.3, 0.12, 0.06), total = c.pick(1.0, 0.4, 0.2);
        if (off < instant && advantage < total) {
            return false;
        }
        double weight = 1 + Math.min(4, off * 4);
        advantage = Math.min(advantage, total * 0.6);
        String detail = String.format(Locale.ROOT, "sapma=%.3f (yatay %.3f, dikey %.3f) hiz=%.3f dy=%.3f beklenen-dy=%.3f",
                off, r.h, r.v, r.speed(), r.dy, r.expectedY);
        return d.flag(type, weight, detail);
    }

    private CheckType classify(MoveResult r) {
        if (r.mode == Mode.GLIDE) {
            return CheckType.ELYTRA_A;
        }
        if (r.mode == Mode.STUCK) {
            return CheckType.NOWEB_A;
        }
        if (r.mode == Mode.WATER || r.mode == Mode.LAVA) {
            return r.v > r.h ? CheckType.JESUS_A : CheckType.WATERSPEED_A;
        }
        if (r.mode == Mode.CLIMB) {
            return CheckType.FASTCLIMB_A;
        }
        if (r.v >= r.h) {
            if (r.waterNear && r.floor > 0.3 && r.dy > -0.05 && standingOnFluid()) {
                return CheckType.JESUS_A;
            }
            if (r.dy > r.expectedY && r.dy > 0.001) {
                if (r.wasGround) {
                    if (r.dy > 0.55 && r.floorEnd < 0.05) {
                        return CheckType.STEP_A;
                    }
                    if (r.dy < 0.41) {
                        return d.combat.recentAttack(6) ? CheckType.CRITICALS_A : CheckType.STEP_A;
                    }
                    return CheckType.HIGHJUMP_A;
                }
                if (r.nearWall) {
                    return CheckType.SPIDER_A;
                }
            }
            return CheckType.FLY_A;
        }
        if (!r.wasGround && r.speed() <= speedBefore / 0.91 + 0.06) {
            return CheckType.STRAFE_A;
        }
        return CheckType.SPEED_A;
    }

    private boolean standingOnFluid() {
        int x = (int) Math.floor(d.move.x), z = (int) Math.floor(d.move.z);
        for (int y = 0; y < 2; y++) {
            BlockInfo b = d.view.at(x, (int) Math.floor(d.move.y - 0.2) - y, z);
            if (b.solid()) {
                return false;
            }
            if (b.fluid > 0) {
                return true;
            }
        }
        return false;
    }

    private boolean slow(MoveResult r) {
        boolean out = false;
        if (in.useSure && r.slowH > 0.01 && r.total() < 0.05) {
            CheckConfig c = d.config(CheckType.NOSLOW_A);
            slowUse += r.slowH;
            if (slowUse > c.pick(1.0, 0.45, 0.25)) {
                slowUse *= 0.5;
                out = d.flag(CheckType.NOSLOW_A, 1, String.format(Locale.ROOT, "fazlalik=%.3f hiz=%.3f esya=%s", r.slowH, r.speed(), d.misc.usedItem()));
            }
        } else {
            slowUse = Math.max(0, slowUse - 0.05);
        }
        if (in.sneakSure && !in.useSure && r.slowH > 0.01 && r.total() < 0.05) {
            CheckConfig c = d.config(CheckType.NOSLOW_B);
            slowSneak += r.slowH;
            if (slowSneak > c.pick(1.0, 0.45, 0.25)) {
                slowSneak *= 0.5;
                out |= d.flag(CheckType.NOSLOW_B, 1, String.format(Locale.ROOT, "fazlalik=%.3f hiz=%.3f", r.slowH, r.speed()));
            }
        } else {
            slowSneak = Math.max(0, slowSneak - 0.05);
        }
        return out;
    }

    // ------------------------------------------------------------------ yer durumu

    private boolean ground(MoveResult r, Pkt p, double nx, double ny, double nz) {
        boolean soft = in.glideMaybe || r.mode != Mode.NORMAL || r.waterNear || r.webNear || r.honeyNear;
        if (d.move.groundMaybe) {
            groundTicks++;
            airTicks = 0;
        } else {
            airTicks++;
            groundTicks = 0;
        }
        boolean out = false;
        if (p.ground && !r.groundPossible && !soft && !r.nearDynamic && r.floor > 0.05) {
            if (!excused(r)) {
                CheckConfig c = d.config(CheckType.NOFALL_A);
                spoofBuffer += fall > 2.5 && r.floor > 0.4 ? 1 : 0.5;
                if (spoofBuffer >= c.pick(3, 1.5, 1)) {
                    spoofBuffer = Math.max(0, spoofBuffer - 0.5);
                    out = d.flag(CheckType.NOFALL_A, 1, String.format(Locale.ROOT, "yere-uzaklik=%.2f dusus=%.1f", Math.min(99, r.floor), fall));
                    if (out) {
                        restoreFall();
                        // Geri cekmek yerine dususu geri yaziyoruz: yere inince hasar normal uygulanir.
                        out = false;
                    }
                }
            }
        } else {
            spoofBuffer = Math.max(0, spoofBuffer - 0.02);
        }
        if (!p.ground && d.move.ground && !soft && !r.nearDynamic && r.floor < 0.001 && onFlat(nx, ny, nz)) {
            if (++silentGround > d.config(CheckType.NOFALL_A).pick(12, 8, 6)) {
                silentGround = 4;
                d.flag(CheckType.NOFALL_A, 1, "yerdeyken havada bildiriyor");
            }
        } else if (p.ground) {
            silentGround = 0;
        }
        if (d.move.ground || soft || d.levitation.max() > 0 || d.slowFalling.max() > 0) {
            fall = 0;
        } else if (r.dy < 0) {
            fall -= r.dy;
        }
        return out;
    }

    private void restoreFall() {
        if (fall > d.player.getFallDistance()) {
            d.player.setFallDistance((float) fall);
        }
    }

    /** Ayak altinda ziplatan ya da ozel bir blok yok mu. */
    private boolean onFlat(double x, double y, double z) {
        BlockInfo b = d.view.at((int) Math.floor(x), (int) Math.floor(y - 0.01), (int) Math.floor(z));
        return b.solid() && !b.traits.is(Traits.SLIME | Traits.BED | Traits.HONEY | Traits.DYNAMIC);
    }

    private boolean sprint(MoveResult r) {
        int t = d.clientTick;
        boolean steady = !in.glideMaybe && d.sprinting && t - d.sprintOn > 5 && r.wasGround && d.move.ground && r.mode == Mode.NORMAL
                && !r.nearWall && r.friction == 0.6 && !r.jumped && r.knocksUsed == 0 && r.total() < 0.004 && d.walkSpeed.steady()
                && !in.hidden && in.attacks == 0 && !r.stepped;
        if (!steady) {
            return false;
        }
        double accel = in.walkSpeed * 1.3;
        double need = r.input * accel;
        double diff = Math.abs(wrap(r.inputAngle - d.move.yaw));
        if (need > in.walkSpeed * 1.12 && diff > 62) {
            sprintBuffer++;
            CheckConfig c = d.config(CheckType.SPRINT_A);
            if (sprintBuffer > c.pick(14, 8, 5)) {
                sprintBuffer *= 0.6;
                return d.flag(CheckType.SPRINT_A, 1, String.format(Locale.ROOT, "aci=%.0f hiz=%.3f", diff, r.speed()));
            }
        } else {
            sprintBuffer = Math.max(0, sprintBuffer - 0.5);
        }
        return false;
    }

    static double wrap(double a) {
        a %= 360;
        return a >= 180 ? a - 360 : a < -180 ? a + 360 : a;
    }

    private boolean phase(MoveResult r) {
        if (excused(r) || r.nearDynamic || in.hidden && in.coarse) {
            return false;
        }
        // Istemcide eksik kalan tek bir blok hile degildir: blok yeniden gonderilir, oyuncu sessizce geri alinir
        heal(d.move.x, d.move.y, d.move.z, 1.8);
        phaseBuffer++;
        CheckConfig c = d.config(CheckType.PHASE_A);
        if (phaseBuffer < c.pick(4, 2, 2)) {
            d.setback(true);
            return false;
        }
        phaseBuffer *= 0.75;
        return d.flag(CheckType.PHASE_A, 1, String.format(Locale.ROOT, "konum=%.1f %.1f %.1f", d.move.x, d.move.y, d.move.z));
    }

    /** Ayagin altindaki blogun icine inildi: istemcide o blok yok. Ancak surekli tekrarlanirsa isaretlenir. */
    private void sink(MoveResult r, double nx, double ny, double nz) {
        d.misc.skipMove();
        advantage = 0;
        if (excused(r)) {
            return;
        }
        heal(nx, ny, nz, Math.min(3, -r.dy + 0.2));
        d.setback(true);
        CheckConfig c = d.config(CheckType.PHASE_A);
        if (++sinkBuffer > c.pick(40, 25, 15)) {
            sinkBuffer *= 0.75;
            d.flag(CheckType.PHASE_A, 1, String.format(Locale.ROOT, "zemine inme konum=%.1f %.1f %.1f", nx, ny, nz));
        }
    }

    /** Govdenin degdigi bloklari istemciye yeniden gonderir. */
    private void heal(double x, double y, double z, double height) {
        if (d.serverTick - healed < 10) {
            return;
        }
        healed = d.serverTick;
        double hw = in.halfWidth;
        for (int bx = (int) Math.floor(x - hw); bx <= (int) Math.floor(x + hw); bx++) {
            for (int bz = (int) Math.floor(z - hw); bz <= (int) Math.floor(z + hw); bz++) {
                if (!d.view.loaded(bx, bz)) {
                    continue;
                }
                for (int by = (int) Math.floor(y - 0.1); by <= (int) Math.floor(y + height); by++) {
                    Block b = d.player.getWorld().getBlockAt(bx, by, bz);
                    if (!b.isEmpty()) {
                        d.player.sendBlockChange(b.getLocation(), b.getBlockData());
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ geri tepme

    private void velocity(MoveResult r) {
        if (knocks.isEmpty()) {
            return;
        }
        for (int i = 0; i < r.knocksUsed && !knocks.isEmpty(); i++) {
            Knock k = knocks.get(0);
            if (k.required && k.set && k.best < 0.02) {
                velocityBuffer = Math.max(0, velocityBuffer - 0.6);
            } else if (k.required && !k.certain && k.best > 0.05) {
                // Baska bir ihtimale denk geldi; kesinlesene kadar beklenir.
                break;
            }
            knocks.remove(0);
        }
        for (Iterator<Knock> it = knocks.iterator(); it.hasNext(); ) {
            Knock k = it.next();
            if (!k.certain) {
                break;
            }
            if (!k.measured) {
                continue;
            }
            it.remove();
            if (!k.required || !k.set || in.hidden && in.coarse && k.horizontal() < 0.2) {
                continue;
            }
            double power = Math.sqrt(k.x * k.x + k.y * k.y + k.z * k.z);
            if (power < 0.15 || k.best < 0.03) {
                velocityBuffer = Math.max(0, velocityBuffer - 0.6);
                continue;
            }
            CheckConfig c = d.config(CheckType.VELOCITY_A);
            if (k.best < c.pick(0.12, 0.06, 0.04) || knocks.size() > 0 || excused(r) || r.nearDynamic) {
                continue;
            }
            velocityBuffer++;
            if (velocityBuffer >= c.pick(4, 2.5, 1.5)) {
                velocityBuffer *= 0.7;
                double pct = Math.max(0, 100 - 100 * k.best / power);
                d.flag(CheckType.VELOCITY_A, 1, String.format(Locale.ROOT, "alinan=%%%.0f sapma=%.3f beklenen=(%.2f %.2f %.2f)", pct, k.best, k.x, k.y, k.z));
            }
        }
    }

    // ------------------------------------------------------------------ zaman

    /** Her hareket 50 ms eder; toplam, istemcinin gecirdigi gercek zamani asamaz. */
    private boolean timer(Pkt p) {
        balance += TICK;
        boolean out = false;
        if (balance > p.time) {
            balance -= TICK;
            CheckConfig c = d.config(CheckType.TIMER_A);
            if (!d.isExempt() && !d.bypassed() && waitingTeleports == 0) {
                timerBuffer++;
                if (timerBuffer > c.pick(8, 3, 1)) {
                    timerBuffer -= 1;
                    out = d.flag(CheckType.TIMER_A, 1, "istemci sunucudan hizli");
                }
            }
        } else {
            timerBuffer = Math.max(0, timerBuffer - 0.01);
        }
        long floor = clockBefore - 150_000_000L;
        long hard = Math.min(p.time - 650_000_000L, clockNow - 150_000_000L);
        balance = Math.max(balance, Math.max(floor, hard));
        return out;
    }

    /** Islem onaylari akarken susan, ardindan bir anda hareket bosaltan baglanti. */
    private boolean blink(Pkt p) {
        if (packetsSinceAck == 1) {
            quietBefore = emptyAcks >= 6 && p.time - emptyAckStart > emptyAcks * 35_000_000L ? p.time - emptyAckStart : 0;
            boolean falling = !arriving() && airTicks > 1 && !claimedGround && last.mode == Mode.NORMAL && !last.webNear && !last.waterNear
                    && !last.nearDynamic && d.levitation.max() == 0 && d.slowFalling.max() == 0;
            if (quietBefore > 300_000_000L && falling) {
                // Havada dusen vanilla istemci her tik hareket gonderir.
                blinkBuffer++;
            }
        } else if (packetsSinceAck == 6 && quietBefore > 300_000_000L && p.time - firstSinceAck < 40_000_000L) {
            blinkBuffer++;
        }
        claimedGround = p.ground;
        CheckConfig c = d.config(CheckType.TIMER_B);
        if (blinkBuffer >= c.pick(5, 3, 2)) {
            blinkBuffer *= 0.5;
            if (!d.isExempt() && !d.bypassed()) {
                return d.flag(CheckType.TIMER_B, 1, "sessizlik=" + quietBefore / 1_000_000 + " ms");
            }
        }
        blinkBuffer = Math.max(0, blinkBuffer - 0.002);
        return false;
    }

    private long quietBefore;

    // ------------------------------------------------------------------ arac

    void onVehicle(Pkt p) {
        d.clientTick++;
        packetsSinceAck++;
        movedSinceAck = true;
        if (!vehicleKnown || !d.inVehicle || d.flightAllowed || d.bypassed()) {
            vehicleKnown = true;
            vx = p.x;
            vy = p.y;
            vz = p.z;
            vehicleAir = 0;
            return;
        }
        double dx = p.x - vx, dy = p.y - vy, dz = p.z - vz;
        vx = p.x;
        vy = p.y;
        vz = p.z;
        double h = Math.sqrt(dx * dx + dz * dz);
        Entity v = d.player.getVehicle();
        if (v == null || h > 8 || Math.abs(dy) > 8) {
            vehicleAir = 0;
            return;
        }
        String type = v.getType().name();
        boolean boat = type.contains("BOAT") || type.contains("RAFT");
        boolean flying = type.contains("GHAST") || type.contains("PHANTOM") || type.contains("DRAGON") || type.contains("NAUTILUS");
        if (flying || !d.player.getWorld().isChunkLoaded((int) Math.floor(p.x) >> 4, (int) Math.floor(p.z) >> 4)) {
            vehicleAir = 0;
            return;
        }
        boolean support = supported(p.x, p.y, p.z, v.getWidth() / 2 + 0.2);
        vehicleAir = support ? 0 : vehicleAir + 1;
        // Tekne her tik 0.04 duser; 12 tik havada kaldiktan sonra yukselmek ya da asili kalmak mumkun degil.
        int free = boat ? 12 : 30;
        if (vehicleAir > free && dy > -0.05) {
            CheckConfig c = d.config(CheckType.VEHICLE_A);
            vehicleBuffer++;
            if (vehicleBuffer > c.pick(16, 8, 5) && !d.plugin.world().pistonNear(d.player.getWorld(), p.x, p.y, p.z)) {
                vehicleBuffer *= 0.5;
                if (d.flag(CheckType.VEHICLE_A, 1, String.format(Locale.ROOT, "arac=%s havada=%d tik dy=%.3f", type, vehicleAir, dy))) {
                    d.player.leaveVehicle();
                }
            }
        } else {
            vehicleBuffer = Math.max(0, vehicleBuffer - 0.25);
        }
        // Devenin atilmasi tik basina 2 bloga cikar
        double max = boat ? 3.8 : type.contains("CAMEL") ? 2.8 : 1.6;
        if (h > max) {
            vehicleSpeedBuffer++;
            if (vehicleSpeedBuffer > d.config(CheckType.VEHICLE_B).pick(12, 6, 3)) {
                vehicleSpeedBuffer *= 0.5;
                if (d.flag(CheckType.VEHICLE_B, 1, String.format(Locale.ROOT, "arac=%s hiz=%.2f", type, h))) {
                    d.player.leaveVehicle();
                }
            }
        } else {
            vehicleSpeedBuffer = Math.max(0, vehicleSpeedBuffer - 0.25);
        }
    }

    private boolean supported(double x, double y, double z, double r) {
        int x1 = (int) Math.floor(x - r), x2 = (int) Math.floor(x + r), z1 = (int) Math.floor(z - r), z2 = (int) Math.floor(z + r);
        for (int bx = x1; bx <= x2; bx++) {
            for (int bz = z1; bz <= z2; bz++) {
                for (int by = (int) Math.floor(y - 1.1); by <= (int) Math.floor(y + 1); by++) {
                    BlockInfo b = d.view.at(bx, by, bz);
                    if (b.solid() || b.fluid > 0 || b.traits.flags != 0 || d.isUncertain(bx, by, bz)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public double advantage() {
        return advantage;
    }

    public int airTicks() {
        return airTicks;
    }

    /** Istemci verilen andan beri istenen sure boyunca hareket paketi gondermeyi surdurdu mu. */
    boolean movingSince(long since, long duration) {
        return lastArrival - since > duration * 0.9 && System.nanoTime() - lastArrival < 3_000_000_000L;
    }

    boolean hidden() {
        return in.hidden;
    }

    /** Koruma duzeyi degisti: eski duzeyin toleransiyla biriken sapmalar yenisinde isaret uretmemeli. */
    void calm() {
        blinkBuffer = 0;
        advantage = 0;
        slowUse = 0;
        slowSneak = 0;
        spoofBuffer = 0;
        sprintBuffer = 0;
        silentGround = 0;
        velocityBuffer = 0;
        timerBuffer = 0;
        vehicleBuffer = 0;
        vehicleSpeedBuffer = 0;
    }
}
