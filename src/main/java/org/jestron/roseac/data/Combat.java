package org.jestron.roseac.data;

import org.bukkit.GameMode;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.util.BoundingBox;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.net.Pkt;
import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Box;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Vurus, nisan ve tiklama kontrolleri. */
public final class Combat {

    /** Bakis kontrolu icin bir sonraki hareket paketini bekleyen vurus. */
    private static final class Hit {
        int target;
        Box box;
        double x, y, z;
        float yaw, pitch;
        double reach;
        double slack;
    }

    private final PlayerData d;
    private final List<Hit> hits = new ArrayList<>(4);

    private int attacks;
    private int lastTarget = -1;
    private long lastAttackTime;
    private int lastAttackAck;
    private int lastAttackTick = -1000;
    private boolean swung;
    private boolean attackedSinceMove;
    private long lastMoveTime;
    private long postCandidate;

    /** Hasari iptal edilecek hedef ve bitis tiki. */
    private int denied = -1;
    private int deniedUntil;
    private int denyAllUntil;

    private double reachBuffer;
    private double boxBuffer;
    private double multiBuffer;
    private double swingBuffer;
    private double wallBuffer;
    private double useBuffer;
    private double postBuffer;
    private double snapBuffer;
    private double clickBuffer;

    // Bakis
    private float lastDeltaYaw;
    private float lastDeltaPitch;
    private double gcdBuffer;
    private double lockBuffer;
    private double snapYaw;
    private int snapTick = -100;
    private int turnedUntil = -1;
    private int turnedTick = -100;

    // Tiklama
    private final int[] intervals = new int[100];
    private int intervalCount;
    private int lastClickTick = -1000;
    private final long[] clickTimes = new long[64];
    private int clickHead;
    private double cpsBuffer;
    private double patternBuffer;

    // TriggerBot
    private int onTargetTicks;
    private int readyTicks;
    private final int[] reactions = new int[24];
    private int reactionCount;
    private int missedSwings;
    private int earlyHits;

    // Hedefin yon degisimine tepki
    private final AimTrack aim = new AimTrack();
    private int aimed = -1;
    private final double[] shares = new double[6];
    private final double[] proofs = new double[6];
    private int measures;
    /** Son olcum insandan hizli bir tepki gosterdi mi: tek basina kesin olmayan bakis belirtilerini dogrular. */
    private boolean mechanical;
    private double turnBuffer;
    private double wrapBuffer;
    private long moveGap;
    /** Bu tikte sag tik yapildi: ardindan gelen kol sallama vurus denemesi degildir. */
    private boolean clickedRight;

    Combat(PlayerData d) {
        this.d = d;
    }

    int attacksThisTick() {
        int a = attacks;
        attacks = 0;
        return a;
    }

    boolean recentAttack(int ticks) {
        return d.clientTick - lastAttackTick <= ticks;
    }

    public boolean denies(int entity) {
        return d.serverTick <= denyAllUntil || entity == denied && d.serverTick <= deniedUntil;
    }

    /** Blok koyma, esya kullanma, varlikla etkilesim: istemci bunlarda da kol sallar (basili tutunca tam 4 tikte bir). */
    void rightClick() {
        clickedRight = true;
    }

    private void deny(int entity, boolean block, int ticks) {
        if (block) {
            denied = entity;
            deniedUntil = d.serverTick + ticks;
        }
    }

    // ------------------------------------------------------------------ vurus

    void onAttack(Pkt p) {
        attacks++;
        // Takilan baglantida birkac tik ust uste binebilir; aradaki islem onayi bunlari ayirir.
        boolean sameMoment = attackedSinceMove && p.id != lastTarget && p.time - lastAttackTime < 8_000_000L && p.acked == lastAttackAck;
        long sinceMove = p.time - lastMoveTime;
        int previous = lastTarget;
        lastTarget = p.id;
        lastAttackTime = p.time;
        lastAttackAck = p.acked;
        lastAttackTick = d.clientTick;
        attackedSinceMove = true;
        denied = -1;
        fresh = p.id;
        freshTime = System.nanoTime();
        freshX = d.move.x;
        freshY = d.move.y;
        freshZ = d.move.z;
        if (d.bypassed()) {
            return;
        }
        if (sameMoment && previous != -1) {
            multiBuffer++;
            CheckConfig c = d.config(CheckType.KILLAURA_A);
            if (multiBuffer >= c.pick(4, 2, 1)) {
                deny(p.id, d.flag(CheckType.KILLAURA_A, 1, "ayni tikte iki hedef"), 2);
            }
        } else {
            multiBuffer = Math.max(0, multiBuffer - 0.02);
        }
        postCandidate = !d.legacy && sinceMove < 8_000_000L && lastMoveTime > 0 ? p.time : 0;
        if (!d.legacy && d.misc.usingItem()) {
            useBuffer++;
            CheckConfig c = d.config(CheckType.KILLAURA_D);
            if (useBuffer >= c.pick(5, 3, 2)) {
                deny(p.id, d.flag(CheckType.KILLAURA_D, 1, "esya=" + d.misc.usedItem()), 2);
            }
        } else {
            useBuffer = Math.max(0, useBuffer - 0.1);
        }
        boolean open = d.misc.menuOpen();
        if (open || d.misc.clickedAt(p.time)) {
            clickBuffer++;
            CheckConfig c = d.config(CheckType.KILLAURA_G);
            // Acik menude istemci vuramaz; menuyu kapatma paketi yolda kalmis olabilir diye biraz daha beklenir
            if (clickBuffer >= c.pick(4, 2, 1) + (open ? 1 : 0)) {
                deny(p.id, d.flag(CheckType.KILLAURA_G, 1, open ? "menu acikken vurus" : "envanter tikiyla ayni tikte"), 2);
            }
        } else {
            clickBuffer = Math.max(0, clickBuffer - 0.02);
        }
        measure(p);
        reaction();
    }

    private double eyeRange() {
        // 1.20.5 oncesi istemci yaratici modda 6 bloktan vurur
        double base = d.player.getGameMode() == GameMode.CREATIVE ? d.protocol < 766 ? 6 : 5 : 3;
        return Math.max(Math.max(base, Compat.attribute(d.player, Compat.ENTITY_RANGE, base)), Compat.attackRange(d.player));
    }

    private void measure(Pkt p) {
        Tracked t = d.tracked.get(p.id);
        if (t == null || d.inVehicle) {
            return;
        }
        Player target = d.plugin.byEntity(p.id);
        if (target == null || target.isInsideVehicle() || target.isSleeping()) {
            return;
        }
        Box feet = t.possible(d.acked, p.time);
        if (feet == null) {
            return;
        }
        double margin = 0.001 + (d.legacy ? 0.1 : 0) + (d.coarse && d.movement.hidden() ? 0.03 : 0);
        double w = Math.max(0.6, target.getWidth()) / 2 + margin;
        double tall = Math.max(1.8, target.getHeight()) + margin;
        Box box = new Box(feet.x1 - w, feet.y1 - margin, feet.z1 - w, feet.x2 + w, feet.y2 + tall, feet.z2 + w);
        double x = d.move.x, y = d.move.y, z = d.move.z;
        double range = eyeRange();
        double distance = 100;
        for (double eye : eyes()) {
            distance = Math.min(distance, box.distance(x, y + eye, z));
        }
        CheckConfig c = d.config(CheckType.REACH_A);
        double limit = range + c.pick(0.12, 0.03, 0.01);
        if (distance > limit && !d.isExempt()) {
            reachBuffer += distance > limit + 0.4 ? 1.5 : 1;
            boolean block = c.enabled && c.block && !d.plugin.settings().onlyAlert;
            if (block) {
                deny(p.id, true, 2);
            }
            if (reachBuffer >= c.pick(4, 2, 1)) {
                d.flag(CheckType.REACH_A, 1 + Math.min(2, distance - range), String.format(Locale.ROOT, "mesafe=%.2f sinir=%.2f ping=%d", distance, range, d.ping()));
                reachBuffer -= 0.5;
            }
            return;
        }
        reachBuffer = Math.max(0, reachBuffer - 0.03);
        Hit h = new Hit();
        h.target = p.id;
        h.box = box;
        h.x = x;
        h.y = y;
        h.z = z;
        h.yaw = d.move.yaw;
        h.pitch = d.move.pitch;
        h.reach = range;
        h.slack = c.pick(0.12, 0.03, 0.01);
        if (hits.size() < 8) {
            hits.add(h);
        }
        if (d.serverTick <= strictUntil && !looksAt(h, h.yaw, h.pitch, 0.25)) {
            deny(p.id, d.config(CheckType.HITBOX_A).block, 1);
        }
    }

    private int strictUntil = -1;

    /** Hasar olayi bu vurustan mi dogdu: baska eklentilerin uzaktan verdigi hasar olculmez. */
    private int fresh = -1;
    private long freshTime;
    private double freshX, freshY, freshZ;

    /**
     * Oyuncu olmayan hedefe uzanma: canavar, end kristali, zirh askisi. Bunlarin gecmis konumu izlenmez;
     * kipirdayabilenlere gecikme ve hizla orantili pay birakilir.
     *
     * @return vurus iptal edilmeli mi
     */
    public boolean reaches(Entity e) {
        if (fresh != e.getEntityId()) {
            return false;
        }
        fresh = -1;
        String type = e.getType().name();
        if (System.nanoTime() - freshTime > 500_000_000L || e instanceof Player || e instanceof Projectile || e instanceof ComplexEntityPart || type.contains("DRAGON")
                || d.bypassed() || d.isExempt() || d.inVehicle || e.isInsideVehicle() || !e.getPassengers().isEmpty()) {
            return false;
        }
        BoundingBox b = e.getBoundingBox();
        Box box = new Box(b.getMinX(), b.getMinY(), b.getMinZ(), b.getMaxX(), b.getMaxY(), b.getMaxZ());
        double distance = 100;
        for (double eye : eyes()) {
            distance = Math.min(distance, box.distance(freshX, freshY + eye, freshZ));
        }
        double range = eyeRange();
        CheckConfig c = d.config(CheckType.REACH_A);
        double limit = range + slack(e instanceof EnderCrystal || e instanceof Hanging, e.getVelocity().length(), d.ping()) + c.pick(0.3, 0.15, 0.05);
        if (distance <= limit || distance > 16) {
            return false;
        }
        reachBuffer++;
        if (reachBuffer >= c.pick(4, 2, 1)) {
            reachBuffer -= 0.5;
            d.flag(CheckType.REACH_A, 1, String.format(Locale.ROOT, "hedef=%s mesafe=%.2f sinir=%.2f ping=%d", type.toLowerCase(Locale.ROOT), distance, range, d.ping()));
        }
        return c.enabled && c.block && !d.plugin.settings().onlyAlert;
    }

    /** Hedefin istemcide gorulen yeri sunucudakinden en cok ne kadar ayri olabilir. */
    static double slack(boolean fixed, double speed, int ping) {
        return fixed ? 0.25 : 0.35 + Math.max(0.35, Math.min(2, speed)) * (Math.min(1000, Math.max(0, ping)) / 50.0 + 4);
    }

    private static final double[] STANDING = {1.62};
    private static final double[] SNEAKING = {1.62, 1.27, 1.54};
    private static final double[] LYING = {1.62, 1.27, 1.54, 0.4};

    /** Istemcinin o an kullaniyor olabilecegi goz yukseklikleri. */
    double[] eyes() {
        double[] e = d.gliding.max() > 0 || d.movement.last.waterNear || d.serverTick <= d.lowPose ? LYING
                : d.sneaking || d.clientTick - d.sneakOff <= 4 ? SNEAKING : STANDING;
        if (d.scale == 1) {
            return e;
        }
        double[] scaled = new double[e.length];
        for (int i = 0; i < e.length; i++) {
            scaled[i] = e[i] * d.scale;
        }
        return scaled;
    }

    private boolean looksAt(Hit h, float yaw, float pitch, double grow) {
        return rayDistance(h, yaw, pitch, grow) >= 0;
    }

    private double rayDistance(Hit h, float yaw, float pitch, double grow) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double dx = -Math.sin(ry) * Math.cos(rp), dy = -Math.sin(rp), dz = Math.cos(ry) * Math.cos(rp);
        Box b = grow > 0 ? h.box.grow(grow, grow) : h.box;
        double best = -1;
        for (double eye : eyes()) {
            double t = b.ray(h.x, h.y + eye, h.z, dx, dy, dz, 8);
            if (t >= 0 && (best < 0 || t < best)) {
                best = t;
            }
        }
        return best;
    }

    /** Hareket paketi uygulanmadan hemen once: bekleyen vuruslar iki bakisla birden degerlendirilir. */
    void beforeMove(Pkt p) {
        float yaw = p.hasRot ? p.yaw : d.move.yaw, pitch = p.hasRot ? p.pitch : d.move.pitch;
        long gap = p.time - lastMoveTime;
        if (!hits.isEmpty()) {
            for (Hit h : hits) {
                resolve(h, yaw, pitch);
            }
            // Istemci takilmadan isliyorsa bir tikte tek kare degil, en az iki uc kare gecer
            if (gap > 30_000_000L && gap < 75_000_000L && moveGap > 30_000_000L && moveGap < 75_000_000L) {
                locked(hits.get(0), yaw, pitch);
            }
            hits.clear();
        }
        moveGap = gap;
        if (attackedSinceMove && !d.bypassed()) {
            if (!swung) {
                swingBuffer++;
                CheckConfig c = d.config(CheckType.KILLAURA_B);
                if (swingBuffer >= c.pick(5, 3, 2)) {
                    swingBuffer *= 0.6;
                    denyNext(d.flag(CheckType.KILLAURA_B, 1, "kol sallama paketi yok"));
                }
            } else {
                swingBuffer = Math.max(0, swingBuffer - 0.25);
            }
        }
        if (postCandidate != 0) {
            // Vurus hareketten hemen sonra geldi; baglanti takilmasi degilse sonraki hareket ~50 ms sonra gelir.
            double ms = (p.time - postCandidate) / 1.0E6;
            if (ms > 38 && ms < 62) {
                postBuffer++;
                CheckConfig c = d.config(CheckType.KILLAURA_E);
                if (postBuffer >= c.pick(12, 7, 5)) {
                    postBuffer *= 0.6;
                    d.flag(CheckType.KILLAURA_E, 1, "vurus hareketten sonra");
                }
            }
            postCandidate = 0;
        } else if (attackedSinceMove) {
            postBuffer = Math.max(0, postBuffer - 0.6);
        }
        attackedSinceMove = false;
        swung = false;
        clickedRight = false;
        lastMoveTime = p.time;
        if (p.hasRot) {
            look(p.yaw, p.pitch);
        } else {
            lastDeltaYaw = 0;
            lastDeltaPitch = 0;
        }
        track(yaw);
        aimAtTarget(yaw, pitch);
    }

    private void denyNext(boolean block) {
        if (block) {
            denyAllUntil = d.serverTick + 4;
        }
    }

    private void resolve(Hit h, float yaw, float pitch) {
        double a = rayDistance(h, h.yaw, h.pitch, 0), b = rayDistance(h, yaw, pitch, 0), c = rayDistance(h, yaw, h.pitch, 0);
        double best = Double.MAX_VALUE;
        for (double v : new double[]{a, b, c}) {
            if (v >= 0) {
                best = Math.min(best, v);
            }
        }
        if (best == Double.MAX_VALUE) {
            boolean close = false;
            for (double eye : eyes()) {
                close |= h.box.grow(0.1, 0.1).contains(h.x, h.y + eye, h.z);
            }
            if (close) {
                return;
            }
            // Kutunun ucuna denk gelen iska yarim sayilir: kutusunu buyuten hile de, hic bakmayan da birikir
            boxBuffer += looksAt(h, yaw, pitch, 0.1) || looksAt(h, h.yaw, h.pitch, 0.1) ? 0.6 : 1;
            CheckConfig cfg = d.config(CheckType.HITBOX_A);
            if (boxBuffer >= cfg.pick(8, 4, 2)) {
                boxBuffer *= 0.7;
                if (d.flag(CheckType.HITBOX_A, 1, String.format(Locale.ROOT, "bakis=%.0f/%.0f hedefe denk gelmiyor", wrap(yaw), pitch))) {
                    strictUntil = d.serverTick + 60;
                }
            }
            return;
        }
        boxBuffer = Math.max(0, boxBuffer - 0.12);
        if (best > h.reach + h.slack) {
            reachBuffer++;
            CheckConfig cfg = d.config(CheckType.REACH_A);
            if (reachBuffer >= cfg.pick(4, 2, 1)) {
                reachBuffer -= 0.5;
                if (d.flag(CheckType.REACH_A, 1, String.format(Locale.ROOT, "mesafe=%.2f sinir=%.2f ping=%d", best, h.reach, d.ping()))) {
                    strictUntil = d.serverTick + 60;
                }
            }
            return;
        }
        if (best > 0.4 && walled(h, h.yaw, h.pitch, best) && walled(h, yaw, pitch, best)) {
            wallBuffer++;
            CheckConfig cfg = d.config(CheckType.KILLAURA_C);
            if (wallBuffer >= cfg.pick(6, 3, 2)) {
                wallBuffer *= 0.6;
                denyNext(d.flag(CheckType.KILLAURA_C, 1, String.format(Locale.ROOT, "mesafe=%.2f arada dolu blok var", best)));
            }
        } else {
            wallBuffer = Math.max(0, wallBuffer - 0.25);
        }
    }

    /** Bakis isini hedefe varmadan kesin dolu bir bloktan geciyor mu. */
    private boolean walled(Hit h, float yaw, float pitch, double distance) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double dx = -Math.sin(ry) * Math.cos(rp), dy = -Math.sin(rp), dz = Math.cos(ry) * Math.cos(rp);
        for (double eye : eyes()) {
            boolean blocked = false;
            for (double t = 0.1; t < distance - 0.3; t += 0.1) {
                double px = h.x + dx * t, py = h.y + eye + dy * t, pz = h.z + dz * t;
                int bx = (int) Math.floor(px), by = (int) Math.floor(py), bz = (int) Math.floor(pz);
                double fx = px - bx, fy = py - by, fz = pz - bz;
                // Kenarlara yakin gecisler isin hatasi olabilir
                if (fx < 0.06 || fx > 0.94 || fy < 0.06 || fy > 0.94 || fz < 0.06 || fz > 0.94) {
                    continue;
                }
                BlockInfo b = d.view.at(bx, by, bz);
                if (b.cube && !d.isUncertain(bx, by, bz)) {
                    blocked = true;
                    break;
                }
            }
            if (!blocked) {
                return false;
            }
        }
        return true;
    }

    private static double wrap(double a) {
        return Movement.wrap(a);
    }

    // ------------------------------------------------------------------ bakis

    /** Sunucu oyuncunun bakisini degistirdi: yaw 360 derece sarilabilir. */
    void turned() {
        turnedUntil = d.serverTick + 20 + d.ping() / 50;
        turnedTick = d.clientTick;
    }

    private void look(float yaw, float pitch) {
        if (d.bypassed()) {
            return;
        }
        if (Math.abs(pitch) > 90.0001f) {
            d.flag(CheckType.BADPACKETS_B, 3, "pitch=" + pitch);
            return;
        }
        float dy = yaw - d.move.yaw, dp = pitch - d.move.pitch;
        float ay = Math.abs(dy), ap = Math.abs(dp);
        boolean fighting = recentAttack(40);
        if (d.isExempt() || d.inVehicle || d.serverTick <= turnedUntil || d.clientTick - turnedTick < 15) {
            lastDeltaYaw = 0;
            lastDeltaPitch = 0;
            return;
        }
        // Vanilla istemci yaw degerini hicbir zaman 360'a sarmaz.
        if (fighting && ay > 320 && ay < 400 && Math.abs(lastDeltaYaw) < 30) {
            // Bakisi degistiren bir eklenti ya da mod tek sefer yapabilir; hile surekli sarar
            if (++wrapBuffer >= 2) {
                d.flag(CheckType.AIM_B, 2, String.format(Locale.ROOT, "donus=%.1f onceki=%.1f", dy, lastDeltaYaw));
            }
        } else {
            wrapBuffer = Math.max(0, wrapBuffer - 5.0E-4);
        }
        if (fighting) {
            snap(dy);
            divisor(ap);
        }
        lastDeltaYaw = dy;
        lastDeltaPitch = dp;
    }

    /** Tek tikte hedefe donup vurma, sonraki tikte ayni aciyla geri donme. */
    private void snap(float dy) {
        double w = wrap(dy);
        if (snapTick == d.clientTick - 1 && Math.abs(w + snapYaw) < 8 && Math.abs(w) > 50 && recentAttack(2)) {
            snapBuffer++;
            CheckConfig c = d.config(CheckType.KILLAURA_F);
            if (snapBuffer >= c.pick(5, 3, 2)) {
                snapBuffer *= 0.6;
                denyNext(d.flag(CheckType.KILLAURA_F, 1, String.format(Locale.ROOT, "donus=%.0f geri=%.0f", snapYaw, w)));
            }
        } else {
            snapBuffer = Math.max(0, snapBuffer - 0.01);
        }
        if (Math.abs(w) > 50) {
            snapYaw = w;
            snapTick = d.clientTick;
        }
    }

    /** Fare hareketi her zaman hassasiyetten gelen bir adimin kati kadar doner. */
    private void divisor(float ap) {
        float before = Math.abs(lastDeltaPitch);
        if (ap < 0.05f || before < 0.05f || ap > 12 || before > 12 || Math.abs(d.move.pitch) > 88 || ap == before) {
            return;
        }
        double a = Math.max(ap, before), b = Math.min(ap, before);
        while (b > 0.0012) {
            double r = a % b;
            if (b - r < 0.0012) {
                r = 0;
            }
            a = b;
            b = r;
        }
        if (a < 0.0085) {
            gcdBuffer++;
            CheckConfig c = d.config(CheckType.AIM_A);
            // Sinematik kamera ve yakinlastirma modlari da fare adimini bozar: tepki olcumu dogrulamadan isaretlenmez
            if (gcdBuffer > c.pick(80, 45, 30) && mechanical) {
                gcdBuffer *= 0.6;
                d.flag(CheckType.AIM_A, 1, String.format(Locale.ROOT, "adim=%.5f", a));
            }
        } else {
            gcdBuffer = Math.max(0, gcdBuffer - 3);
        }
    }

    /** Durgun bakistan tek tikte hedefin ustune donup ayni tikte vurma. Insanin donusu hizlanir, yavaslar, sonra tiklar. */
    private void locked(Hit h, float yaw, float pitch) {
        double turn = Math.abs(wrap(yaw - h.yaw));
        boolean sudden = turn > 35 && Math.abs(lastDeltaYaw) < 5 && d.serverTick > turnedUntil && !looksAt(h, h.yaw, h.pitch, 0.3) && looksAt(h, yaw, pitch, 0);
        if (!sudden) {
            turnBuffer = Math.max(0, turnBuffer - 0.15);
            return;
        }
        turnBuffer++;
        CheckConfig c = d.config(CheckType.KILLAURA_H);
        if (turnBuffer >= c.pick(6, 4, 3)) {
            turnBuffer *= 0.6;
            denyNext(d.flag(CheckType.KILLAURA_H, 1, String.format(Locale.ROOT, "tek tikte donus=%.0f onceki=%.1f", turn, Math.abs(lastDeltaYaw))));
        }
    }

    /** Hedefin beklenmedik hareketine farenin kac tikte uydugunu surekli olcer. */
    private void track(float yaw) {
        Tracked t = lastTarget < 0 || !recentAttack(60) ? null : d.tracked.get(lastTarget);
        if (t == null || !t.shown() || d.bypassed() || d.isExempt() || d.inVehicle || d.gliding.max() > 0 || d.serverTick <= turnedUntil) {
            aim.cut();
            return;
        }
        if (aimed != lastTarget) {
            aimed = lastTarget;
            aim.cut();
        }
        aim.feed(d.move.x, d.move.z, t.shownX(), t.shownZ(), yaw);
        if (!aim.full() || !aim.measure()) {
            return;
        }
        mechanical = aim.early > 0.2 && aim.sure > 2.5;
        shares[measures % shares.length] = aim.early;
        proofs[measures % proofs.length] = aim.sure;
        measures++;
        CheckConfig c = d.config(CheckType.AIM_D);
        int used = verdict(shares, proofs, measures, c.pick(15, 12, 10), c.pick(10, 8, 7));
        if (used > 0) {
            double share = 0;
            for (int i = 1; i <= used; i++) {
                share += shares[(measures - i) % shares.length] / used;
            }
            measures = 0;
            d.flag(CheckType.AIM_D, 2, String.format(Locale.ROOT, "hedefe aninda uyma=%%%.0f (insan ~%%0) olcum=%d", 100 * Math.min(1, share), used));
        }
    }

    /**
     * @return karar icin yeten olcum sayisi (1, 3 ya da 6); yetmiyorsa 0
     */
    static int verdict(double[] shares, double[] proofs, int measures, double alone, double together) {
        int n = shares.length, last = (measures - 1) % n;
        if (shares[last] > 0.4 && proofs[last] > alone) {
            return 1;
        }
        for (int k = 3; k <= 6 && k <= measures; k += 3) {
            double share = 0, proof = 0, low = 9;
            for (int i = 1; i <= k; i++) {
                int at = (measures - i) % n;
                share += shares[at] / k;
                proof += proofs[at];
                low = Math.min(low, shares[at]);
            }
            if (share > 0.3 && low > 0.1 && proof / Math.sqrt(k) > together) {
                return k;
            }
        }
        return 0;
    }

    private void aimAtTarget(float yaw, float pitch) {
        readyTicks++;
        if (!recentAttack(60) || lastTarget < 0 || d.bypassed()) {
            onTargetTicks = 0;
            return;
        }
        Tracked t = d.tracked.get(lastTarget);
        if (t == null || !t.shown()) {
            onTargetTicks = 0;
            return;
        }
        double[] c = {t.shownX(), t.shownY(), t.shownZ()};
        double ex = d.move.x, ez = d.move.z;
        double dx = c[0] - ex, dz = c[2] - ez;
        double flat = Math.sqrt(dx * dx + dz * dz);
        Hit h = new Hit();
        h.x = ex;
        h.y = d.move.y;
        h.z = ez;
        h.box = new Box(c[0] - 0.3, c[1], c[2] - 0.3, c[0] + 0.3, c[1] + 1.8, c[2] + 0.3);
        double hit = rayDistance(h, yaw, pitch, 0);
        if (hit >= 0 && hit <= eyeRange()) {
            onTargetTicks++;
        } else {
            onTargetTicks = 0;
        }
        // Merkeze kilitlenme: hedef acisal olarak hareket ederken fare hatasi hic olusmuyor
        if (flat < 1.2 || flat > 6) {
            return;
        }
        double ideal = Math.toDegrees(Math.atan2(-dx, dz));
        double error = Math.abs(wrap(yaw - ideal));
        double turn = Math.abs(yaw - d.move.yaw);
        if (turn > 1.5 && error < 0.35) {
            lockBuffer++;
            CheckConfig cfg = d.config(CheckType.AIM_C);
            if (lockBuffer > cfg.pick(24, 14, 9)) {
                lockBuffer *= 0.6;
                d.flag(CheckType.AIM_C, 1, String.format(Locale.ROOT, "hata=%.3f derece donus=%.1f", error, turn));
            }
        } else if (turn > 1.5) {
            lockBuffer = Math.max(0, lockBuffer - 1.5);
        }
    }

    // ------------------------------------------------------------------ TriggerBot

    /** Vurus bekleme suresi doldugunda ve nisan hedefe girdiginde kac tikte tepki verildigi. */
    private void reaction() {
        int wait = readyTicks - cooldownTicks(), since = Math.min(onTargetTicks, wait);
        readyTicks = 0;
        if (wait < 0 && wait > -8 && onTargetTicks > 0) {
            // Bekleme dolmadan vurmak insan isidir; hile hep tam dolunca vurur
            earlyHits++;
        }
        if (since < 0 || onTargetTicks > 40 || !timed()) {
            return;
        }
        reactions[reactionCount % reactions.length] = since;
        reactionCount++;
        if (reactionCount < reactions.length || reactionCount % 6 != 0) {
            return;
        }
        double sum = 0;
        for (int r : reactions) {
            sum += r;
        }
        double mean = sum / reactions.length, var = 0;
        for (int r : reactions) {
            var += (r - mean) * (r - mean);
        }
        double dev = Math.sqrt(var / reactions.length);
        CheckConfig c = d.config(CheckType.TRIGGERBOT_A);
        if (mean < c.pick(0.6, 1.0, 1.4) && dev < c.pick(0.5, 0.8, 1.0) && missedSwings <= 1 && earlyHits <= 1) {
            d.flag(CheckType.TRIGGERBOT_A, 1, String.format(Locale.ROOT, "tepki=%.2f tik sapma=%.2f bosa-vurus=%d", mean, dev, missedSwings));
        }
        missedSwings = 0;
        earlyHits = 0;
    }

    /**
     * Tepki suresi yalnizca konumu izlenen bir oyuncuya karsi olculebilir: canavarda nisanin ne zaman girdigi bilinmez,
     * ucarak gecerken de hedef nisanda bir iki tik kalir, herkes "aninda" vurmus gorunur.
     */
    private boolean timed() {
        Player target = d.tracked.containsKey(lastTarget) ? d.plugin.byEntity(lastTarget) : null;
        return target != null && !target.isGliding() && d.gliding.max() == 0 && d.move.speed() < 0.5;
    }

    private int cooldownTicks() {
        double speed = Math.max(0.1, Compat.attribute(d.player, Compat.ATTACK_SPEED, 4));
        return (int) Math.ceil(20 / speed);
    }

    // ------------------------------------------------------------------ tiklama

    void onSwing(Pkt p) {
        swung = true;
        boolean right = clickedRight && !attackedSinceMove;
        clickedRight = false;
        if (right || d.building.digging() || d.bypassed()) {
            lastClickTick = -1000;
            return;
        }
        if (recentAttack(60) && lastAttackTick != d.clientTick) {
            missedSwings++;
        }
        clickTimes[clickHead++ & 63] = p.time;
        int cps = 0;
        for (long t : clickTimes) {
            if (t != 0 && p.time - t < 1_000_000_000L) {
                cps++;
            }
        }
        CheckConfig c = d.config(CheckType.AUTOCLICKER_A);
        int limit = d.plugin.checks().maxCps;
        if (cps > limit) {
            cpsBuffer++;
            if (c.enabled && c.block && !d.plugin.settings().onlyAlert) {
                denied = lastTarget;
                deniedUntil = d.serverTick;
            }
            if (cpsBuffer > c.pick(40, 20, 10)) {
                cpsBuffer = 0;
                d.flag(CheckType.AUTOCLICKER_A, 1, "cps=" + cps + " sinir=" + limit);
            }
        } else {
            cpsBuffer = Math.max(0, cpsBuffer - 0.5);
        }
        pattern();
    }

    /** Uzun sure ayni ritimde tiklama: insan eli 100 tiklamada tik duzeyinde sabit kalamaz. */
    private void pattern() {
        int delta = d.clientTick - lastClickTick;
        lastClickTick = d.clientTick;
        if (delta <= 0 || delta > 12) {
            return;
        }
        intervals[intervalCount++] = delta;
        if (intervalCount < intervals.length) {
            return;
        }
        intervalCount = 0;
        double sum = 0;
        for (int v : intervals) {
            sum += v;
        }
        double mean = sum / intervals.length, var = 0;
        for (int v : intervals) {
            var += (v - mean) * (v - mean);
        }
        double dev = Math.sqrt(var / intervals.length);
        // mean ~1: her tik tiklama (cok hizli tiklayan oyuncu da burada toplanir), bilgi vermez
        if (mean > 1.5 && mean < 8 && dev < d.config(CheckType.AUTOCLICKER_B).pick(0.12, 0.2, 0.28)) {
            patternBuffer++;
            if (patternBuffer >= 2) {
                d.flag(CheckType.AUTOCLICKER_B, 1, String.format(Locale.ROOT, "ortalama=%.2f tik sapma=%.3f", mean, dev));
            }
        } else {
            patternBuffer = Math.max(0, patternBuffer - 0.5);
        }
    }

    public int cps() {
        long n = System.nanoTime();
        int cps = 0;
        for (long t : clickTimes) {
            if (t != 0 && n - t < 1_000_000_000L) {
                cps++;
            }
        }
        return cps;
    }

    /** Koruma duzeyi degisti: eski duzeyin toleransiyla biriken sapmalar yenisinde isaret uretmemeli. */
    void calm() {
        reachBuffer = 0;
        boxBuffer = 0;
        multiBuffer = 0;
        swingBuffer = 0;
        wallBuffer = 0;
        useBuffer = 0;
        postBuffer = 0;
        snapBuffer = 0;
        clickBuffer = 0;
        gcdBuffer = 0;
        lockBuffer = 0;
        turnBuffer = 0;
        wrapBuffer = 0;
        measures = 0;
        cpsBuffer = 0;
        patternBuffer = 0;
    }
}
