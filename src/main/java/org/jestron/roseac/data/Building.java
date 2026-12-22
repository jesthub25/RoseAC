package org.jestron.roseac.data;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.net.Pkt;
import org.jestron.roseac.world.BlockInfo;
import org.jestron.roseac.world.Box;
import org.jestron.roseac.world.Traits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Blok koyma ve kirma kontrolleri. */
public final class Building {

    private static final class Look {
        int x, y, z;
        boolean dig;
        double px, py, pz;
        float yaw, pitch;
        Float extraYaw;
        Float extraPitch;
    }

    private final PlayerData d;
    private final List<Look> looks = new ArrayList<>(4);
    private Float extraYaw;
    private Float extraPitch;

    /** BlockPlaceEvent sirasinda blok dunyaya coktan yazilmistir; yerinde ne oldugu burada tutulur. */
    private Block placing;
    private Material replaced;

    private int denyPlaceUntil = -1;
    private int denyBreakUntil = -1;

    private double rotateBuffer;
    private double faceBuffer;
    private double airBuffer;
    private double reachBuffer;
    private double digBuffer;
    private double nukeBuffer;
    private double placeBuffer;
    private final long[] places = new long[64];
    private int placeHead;

    // Kirma
    private boolean digging;
    private int lastDigTick = -100;
    private int digX, digY, digZ;
    private int digSeq;
    private long digTime;
    private float digSpeed;
    private boolean digKnown;
    private int stopSeq;
    private long stopTime;
    private double debt;
    private int startsSinceMove;
    private long firstStart;
    private int startSeq;

    Building(PlayerData d) {
        this.d = d;
    }

    boolean digging() {
        return digging || d.clientTick - lastDigTick <= 6;
    }

    /** 1.17+ istemcinin sag tikla birlikte gonderdigi kesin bakis. */
    void extraLook(float yaw, float pitch) {
        extraYaw = yaw;
        extraPitch = pitch;
        for (Look l : looks) {
            if (l.extraYaw == null) {
                l.extraYaw = yaw;
                l.extraPitch = pitch;
            }
        }
    }

    // ------------------------------------------------------------------ koyma

    void onPlace(Pkt p) {
        int dx = p.face == 4 ? -1 : p.face == 5 ? 1 : 0, dy = p.face == 0 ? -1 : p.face == 1 ? 1 : 0, dz = p.face == 2 ? -1 : p.face == 3 ? 1 : 0;
        int until = d.net.sent + 4;
        if (!d.view.loaded(p.bx, p.bz)) {
            return;
        }
        BlockInfo clicked = d.view.at(p.bx, p.by, p.bz);
        if (placing != null && placing.getX() == p.bx && placing.getY() == p.by && placing.getZ() == p.bz) {
            clicked = new BlockInfo(new Traits(replaced.name()), BlockInfo.EMPTY, replaced == Material.WATER || replaced == Material.LAVA ? 1 : 0, false);
        }
        boolean known = !d.isUncertain(p.bx, p.by, p.bz);
        // Istemci bloku sunucudan once koyar; sonuc kesinlesene kadar iki ihtimal de gecerlidir.
        d.changed(p.bx + dx, p.by + dy, p.bz + dz, until, 6);
        d.changed(p.bx, p.by, p.bz, until, 6);
        d.changed(p.bx, p.by + 1, p.bz, until, 6);
        if (d.bypassed() || d.isExempt()) {
            return;
        }
        double rx = p.x - p.bx - 0.5, ry = p.y - p.by - 0.5, rz = p.z - p.bz - 0.5;
        // Piston kolu gibi bazi sekiller kendi blogunun disina tasar
        double edge = known && clicked.cube ? 0.5011 : 0.8;
        if (Math.abs(rx) > edge || Math.abs(ry) > edge || Math.abs(rz) > edge) {
            if (d.flag(CheckType.SCAFFOLD_C, 2, String.format(Locale.ROOT, "nokta=(%.2f %.2f %.2f)", rx + 0.5, ry + 0.5, rz + 0.5))) {
                denyPlace(2);
            }
            return;
        }
        if (tooFar(p.bx, p.by, p.bz)) {
            denyPlace(1);
            return;
        }
        if (known && !clicked.solid() && (clicked.traits.name.endsWith("air") || clicked.fluid > 0 && clicked.traits.is(Traits.WATER | Traits.LAVA)
                && !clicked.traits.name.contains("kelp") && !clicked.traits.name.contains("seagrass"))) {
            airBuffer++;
            CheckConfig c = d.config(CheckType.AIRPLACE_A);
            if (airBuffer >= c.pick(4, 2, 1)) {
                airBuffer *= 0.7;
                if (d.flag(CheckType.AIRPLACE_A, 1, "tiklanan=" + clicked.traits.name)) {
                    denyPlace(1);
                }
            }
        } else {
            airBuffer = Math.max(0, airBuffer - 0.2);
        }
        if (known && clicked.cube && hiddenFace(p)) {
            faceBuffer++;
            CheckConfig c = d.config(CheckType.SCAFFOLD_B);
            if (faceBuffer >= c.pick(4, 2, 1)) {
                faceBuffer *= 0.7;
                if (d.flag(CheckType.SCAFFOLD_B, 1, "yuz=" + faceName(p.face))) {
                    denyPlace(1);
                }
            }
        } else {
            faceBuffer = Math.max(0, faceBuffer - 0.2);
        }
        look(p.bx, p.by, p.bz, false);
    }

    private static String faceName(int f) {
        return new String[]{"alt", "ust", "kuzey", "guney", "bati", "dogu"}[f];
    }

    private void denyPlace(int ticks) {
        denyPlaceUntil = Math.max(denyPlaceUntil, d.serverTick + ticks);
    }

    /** Goz, tiklanan yuzun arkasindaysa o yuz gorulemez. */
    private boolean hiddenFace(Pkt p) {
        double e = 0.05;
        double x = d.move.x, z = d.move.z;
        for (double eye : d.combat.eyes()) {
            double y = d.move.y + eye;
            boolean hidden;
            switch (p.face) {
                case 0:
                    hidden = y > p.by + e;
                    break;
                case 1:
                    hidden = y < p.by + 1 - e;
                    break;
                case 2:
                    hidden = z > p.bz + e;
                    break;
                case 3:
                    hidden = z < p.bz + 1 - e;
                    break;
                case 4:
                    hidden = x > p.bx + e;
                    break;
                default:
                    hidden = x < p.bx + 1 - e;
                    break;
            }
            boolean inside = x > p.bx - e && x < p.bx + 1 + e && y > p.by - e && y < p.by + 1 + e && z > p.bz - e && z < p.bz + 1 + e;
            if (!hidden || inside) {
                return false;
            }
        }
        return true;
    }

    private boolean tooFar(int bx, int by, int bz) {
        double base = d.player.getGameMode() == GameMode.CREATIVE ? 5 : 4.5;
        double range = Math.max(base, Compat.attribute(d.player, Compat.BLOCK_RANGE, base));
        Box b = new Box(bx, by, bz, bx + 1, by + 1, bz + 1);
        double best = 100;
        for (double eye : d.combat.eyes()) {
            best = Math.min(best, b.distance(d.move.x, d.move.y + eye, d.move.z));
        }
        CheckConfig c = d.config(CheckType.BLOCKREACH_A);
        if (best <= range + c.pick(0.5, 0.2, 0.1)) {
            reachBuffer = Math.max(0, reachBuffer - 0.1);
            return false;
        }
        if (best > 64) {
            return false;
        }
        reachBuffer++;
        return reachBuffer >= c.pick(4, 2, 1) && d.flag(CheckType.BLOCKREACH_A, 1, String.format(Locale.ROOT, "mesafe=%.2f sinir=%.2f", best, range));
    }

    private void look(int x, int y, int z, boolean dig) {
        if (looks.size() > 8) {
            return;
        }
        Look l = new Look();
        l.x = x;
        l.y = y;
        l.z = z;
        l.dig = dig;
        l.px = d.move.x;
        l.py = d.move.y;
        l.pz = d.move.z;
        l.yaw = d.move.yaw;
        l.pitch = d.move.pitch;
        l.extraYaw = extraYaw;
        l.extraPitch = extraPitch;
        looks.add(l);
    }

    void beforeMove(Pkt p) {
        startsSinceMove = 0;
        if (!looks.isEmpty()) {
            float yaw = p.hasRot ? p.yaw : d.move.yaw, pitch = p.hasRot ? p.pitch : d.move.pitch;
            for (Look l : looks) {
                resolve(l, yaw, pitch);
            }
            looks.clear();
        }
        extraYaw = null;
        extraPitch = null;
    }

    private void resolve(Look l, float yaw, float pitch) {
        double grow = d.coarse ? 0.1 : 0.06;
        Box box = new Box(l.x, l.y, l.z, l.x + 1, l.y + 1, l.z + 1).grow(grow, grow);
        boolean hit = ray(l, box, l.yaw, l.pitch) || ray(l, box, yaw, pitch) || ray(l, box, yaw, l.pitch)
                || l.extraYaw != null && ray(l, box, l.extraYaw, l.extraPitch);
        if (l.dig) {
            if (hit) {
                digBuffer = Math.max(0, digBuffer - 0.4);
                return;
            }
            digBuffer++;
            CheckConfig c = d.config(CheckType.NUKER_B);
            if (digBuffer >= c.pick(8, 4, 2)) {
                digBuffer *= 0.75;
                if (d.flag(CheckType.NUKER_B, 1, String.format(Locale.ROOT, "blok=%d %d %d bakis=%.0f/%.0f", l.x, l.y, l.z, Movement.wrap(yaw), pitch))) {
                    denyBreakUntil = d.serverTick + 6;
                }
            }
            return;
        }
        if (hit) {
            rotateBuffer = Math.max(0, rotateBuffer - 0.3);
            return;
        }
        rotateBuffer++;
        CheckConfig c = d.config(CheckType.SCAFFOLD_A);
        if (rotateBuffer >= c.pick(6, 3, 2)) {
            rotateBuffer *= 0.75;
            if (d.flag(CheckType.SCAFFOLD_A, 1, String.format(Locale.ROOT, "blok=%d %d %d bakis=%.0f/%.0f", l.x, l.y, l.z, Movement.wrap(yaw), pitch))) {
                denyPlace(6);
            }
        }
    }

    private boolean ray(Look l, Box box, float yaw, float pitch) {
        double ry = Math.toRadians(yaw), rp = Math.toRadians(pitch);
        double dx = -Math.sin(ry) * Math.cos(rp), dy = -Math.sin(rp), dz = Math.cos(ry) * Math.cos(rp);
        for (double eye : d.combat.eyes()) {
            if (box.ray(l.px, l.py + eye, l.pz, dx, dy, dz, 8) >= 0) {
                return true;
            }
        }
        return false;
    }

    public void placing(Block block, Material before) {
        placing = block;
        replaced = before;
    }

    /** BlockPlaceEvent icinde: yerlestirme iptal edilmeli mi. */
    public boolean placeDenied(int x, int y, int z) {
        if (d.bypassed()) {
            return false;
        }
        if (d.serverTick <= denyPlaceUntil) {
            return true;
        }
        long now = System.nanoTime();
        places[placeHead++ & 63] = now;
        int count = 0;
        for (long t : places) {
            if (t != 0 && now - t < 1_000_000_000L) {
                count++;
            }
        }
        int limit = d.plugin.checks().maxPlaces;
        if (d.player.getGameMode() != GameMode.CREATIVE && count > limit) {
            placeBuffer++;
            if (placeBuffer >= d.config(CheckType.FASTPLACE_A).pick(12, 6, 3)) {
                placeBuffer = 0;
                return d.flag(CheckType.FASTPLACE_A, 1, "saniyede=" + count + " sinir=" + limit);
            }
        } else {
            placeBuffer = Math.max(0, placeBuffer - 0.5);
        }
        return false;
    }

    // ------------------------------------------------------------------ kirma

    void onDig(Pkt p) {
        switch (p.name) {
            case "START_DESTROY_BLOCK":
                start(p);
                break;
            case "STOP_DESTROY_BLOCK":
                stopSeq = p.acked;
                stopTime = p.time;
                digging = false;
                lastDigTick = d.clientTick;
                d.changed(p.bx, p.by, p.bz, d.net.sent + 4, 6);
                break;
            case "ABORT_DESTROY_BLOCK":
                digging = false;
                lastDigTick = d.clientTick;
                break;
            default:
                break;
        }
    }

    private void start(Pkt p) {
        boolean another = startsSinceMove > 0 && p.acked == startSeq && p.time - firstStart < 6_000_000L
                && (p.bx != digX || p.by != digY || p.bz != digZ);
        if (startsSinceMove == 0) {
            firstStart = p.time;
            startSeq = p.acked;
        }
        startsSinceMove++;
        digging = true;
        lastDigTick = d.clientTick;
        digX = p.bx;
        digY = p.by;
        digZ = p.bz;
        digSeq = p.acked;
        digTime = p.time;
        digKnown = d.view.loaded(p.bx, p.bz);
        Block b = digKnown ? d.player.getWorld().getBlockAt(p.bx, p.by, p.bz) : null;
        digSpeed = b == null ? -1 : Compat.breakSpeed(b, d.player);
        if (digSpeed >= 1 || d.player.getGameMode() == GameMode.CREATIVE) {
            d.changed(p.bx, p.by, p.bz, d.net.sent + 4, 6);
        }
        if (d.bypassed() || d.isExempt() || d.player.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        if (another) {
            nukeBuffer++;
            CheckConfig c = d.config(CheckType.NUKER_A);
            if (nukeBuffer >= c.pick(6, 3, 2)) {
                nukeBuffer *= 0.75;
                if (d.flag(CheckType.NUKER_A, 1, "ayni tikte " + startsSinceMove + " blok")) {
                    denyBreakUntil = d.serverTick + 4;
                }
            }
        } else {
            nukeBuffer = Math.max(0, nukeBuffer - 0.1);
        }
        if (tooFar(p.bx, p.by, p.bz)) {
            denyBreakUntil = d.serverTick + 2;
            return;
        }
        look(p.bx, p.by, p.bz, true);
    }

    void worldChanged() {
        digging = false;
        digKnown = false;
        looks.clear();
    }

    /** Kazma sirasinda hiz artabilir (etki, yere inme); en yuksek hiz esas alinir. */
    void serverTick() {
        if (digging && digKnown && digSpeed >= 0 && digSpeed < 1) {
            if (Math.abs(digX - d.move.x) > 12 || Math.abs(digZ - d.move.z) > 12 || !d.view.loaded(digX, digZ)) {
                // Kazarken isinlandi: uzaktaki parca yuklenmemeli
                digging = false;
                digKnown = false;
                return;
            }
            Block b = d.player.getWorld().getBlockAt(digX, digY, digZ);
            digSpeed = Math.max(digSpeed, Compat.breakSpeed(b, d.player));
        }
    }

    /** BlockBreakEvent icinde: kirma iptal edilmeli mi. */
    public boolean breakDenied(Block b) {
        if (d.bypassed() || d.player.getGameMode() == GameMode.CREATIVE) {
            return false;
        }
        if (d.serverTick <= denyBreakUntil) {
            return true;
        }
        if (!digKnown || b.getX() != digX || b.getY() != digY || b.getZ() != digZ || digSpeed < 0) {
            return false;
        }
        digKnown = false;
        float speed = Math.max(digSpeed, Compat.breakSpeed(b, d.player));
        if (speed <= 0 || speed >= 1) {
            return false;
        }
        int need = (int) Math.ceil(1 / speed - 1.0E-4) - 1;
        boolean stopped = stopTime > digTime;
        long end = stopped ? stopTime : System.nanoTime();
        int byAck = (stopped ? stopSeq : d.net.acked) - digSeq;
        double elapsed = Math.max(byAck, (end - digTime) / 5.0E7);
        double missing = need - elapsed - 1;
        if (missing <= 0) {
            debt = Math.max(0, debt * 0.85 - 0.5);
            return false;
        }
        debt += missing;
        CheckConfig c = d.config(CheckType.FASTBREAK_A);
        if (debt > c.pick(12, 5, 2.5)) {
            debt *= 0.6;
            return d.flag(CheckType.FASTBREAK_A, 1, String.format(Locale.ROOT, "blok=%s sure=%.1f/%d tik", b.getType().name().toLowerCase(Locale.ROOT), elapsed, need));
        }
        return false;
    }

    /** Koruma duzeyi degisti: eski duzeyin toleransiyla biriken sapmalar yenisinde isaret uretmemeli. */
    void calm() {
        rotateBuffer = 0;
        faceBuffer = 0;
        airBuffer = 0;
        reachBuffer = 0;
        digBuffer = 0;
        nukeBuffer = 0;
        placeBuffer = 0;
        debt = 0;
    }
}
