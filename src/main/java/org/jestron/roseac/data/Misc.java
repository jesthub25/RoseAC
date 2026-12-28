package org.jestron.roseac.data;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.net.Connection;
import org.jestron.roseac.net.Pkt;
import org.jestron.roseac.physics.MoveResult;
import org.jestron.roseac.physics.MoveResult.Mode;

import java.util.Locale;

/** Envanter, esya kullanimi, baglanti ve istatistik kontrolleri. */
public final class Misc {

    /** Bu sunucuda gecikme paketlerine en az bir istemci cevap verdi mi (bozuk vekil sunucuda herkesi atmamak icin). */
    private static volatile boolean anyAck;

    private static final BlockFace[] FACES = {BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final PlayerData d;

    private boolean released = true;
    private String used = "";
    private boolean clicked;
    private long clickTime;
    private int slotMismatch;
    /** Sunucunun sectigi yuva: istemci bunu bir kez geri bildirir. */
    private int forced = -1;
    private double moveBuffer;
    private double openBuffer;
    private int containerSeq = Integer.MAX_VALUE;
    private boolean containerOpen;
    private double repeatBuffer;
    private double hungerBuffer;

    // Sandik bosaltma
    private final double[] gaps = new double[12];
    private int gapCount;
    private long lastQuick;
    private int lastQuickSlot = -1;
    private double stealBuffer;

    // Gizli fisek
    final RocketSwap rockets = new RocketSwap(this::hiddenRocket);
    /** Ana el, sol el: ust uste gelen isaretler ve sonuncusunun ani. */
    private final int[] hidden = new int[2];
    private final long[] hiddenAt = new long[2];
    /** Insan disi hizli kullanimlar ve sonuncusundan beri atilan fisekler. */
    private int quick;
    private int rocketsSince;
    private int rocketsBlocked = -1;

    // Totem
    private int popSeq = Integer.MAX_VALUE;
    private long popTime;
    private double totemBuffer;

    // Baglanti
    private double skipBuffer;
    private double pingBuffer;
    private long lastKeepAlive;

    // XRay
    private int stone;
    private Location lastVein;
    private Material lastVeinType;
    private int veins;
    private long mineWindow;

    // Balik
    private long biteTime;
    private double fishBuffer;
    private final double[] reels = new double[6];
    private int reelCount;

    Misc(PlayerData d) {
        this.d = d;
    }

    // ------------------------------------------------------------------ esya

    void onUse(Pkt p) {
        rockets.use(p.offHand, p.time);
        released = false;
        used = (p.offHand ? d.player.getInventory().getItemInOffHand() : d.player.getInventory().getItemInMainHand()).getType().name().toLowerCase(Locale.ROOT);
    }

    void onDig(Pkt p) {
        switch (p.name) {
            case "RELEASE_USE_ITEM":
                released = true;
                break;
            case "SWAP_ITEM_WITH_OFFHAND":
            case "SWAP_HELD_ITEMS":
                released = true;
                rockets.swap(RocketSwap.Way.HANDS, p.time);
                totemBack(p);
                break;
            case "DROP_ITEM":
            case "DROP_ALL_ITEMS":
                released = true;
                break;
            default:
                break;
        }
    }

    boolean holdingUse() {
        return !released;
    }

    /** Istemci kesin olarak esya kullaniyor mu (yeme, yay germe, kalkan). */
    boolean usingItem() {
        return !released && d.handSlows && d.handRaised > 4 + d.ping() / 50;
    }

    String usedItem() {
        return used;
    }

    void onSlot(Pkt p) {
        rockets.swap(RocketSwap.Way.SLOT, p.time);
        released = true;
        repeated(p.id == d.slot && p.id != forced, "yuva " + p.id);
        forced = -1;
        d.slot = p.id;
        slotMismatch = 0;
    }

    /** Eldeki yuvayi sunucu (baska bir eklenti) degistirdiyse istemcinin geri donusu tekrar sayilmaz. */
    private void followSlot() {
        int held = d.player.getInventory().getHeldItemSlot();
        if (held == d.slot) {
            slotMismatch = 0;
        } else if (++slotMismatch > 3) {
            slotMismatch = 0;
            d.slot = held;
            forced = held;
        }
    }

    void repeated(boolean same, String what) {
        if (!same) {
            repeatBuffer = Math.max(0, repeatBuffer - 0.1);
            return;
        }
        if (++repeatBuffer >= d.config(CheckType.BADPACKETS_C).pick(6, 3, 2) && !d.bypassed()) {
            repeatBuffer *= 0.6;
            d.flag(CheckType.BADPACKETS_C, 1, what);
        }
    }

    void onAbilities(Pkt p) {
        if (p.flag && !d.flightAllowed && !d.isExempt() && !d.bypassed()) {
            if (d.flag(CheckType.FLY_B, 2, "izin yokken ucus paketi")) {
                d.player.setFlying(false);
                d.setback(true);
            }
        }
    }

    // ------------------------------------------------------------------ envanter

    void onClick(Pkt p) {
        clicked = true;
        clickTime = p.time;
        rockets.swap(RocketSwap.Way.CLICK, p.time);
        if (p.slot < -999 || p.slot > 1000) {
            d.flag(CheckType.BADPACKETS_A, 2, "envanter yuvasi=" + p.slot);
        }
        if (p.id == 0 && (p.slot == 45 || p.name.equals("SWAP") && p.button == 40)) {
            totemBack(p);
        }
        if (d.bypassed() || p.id == 0 || !p.name.equals("QUICK_MOVE")) {
            return;
        }
        double gap = (p.time - lastQuick) / 1.0E6;
        lastQuick = p.time;
        if (p.slot == lastQuickSlot || gap > 600) {
            gapCount = 0;
            lastQuickSlot = p.slot;
            return;
        }
        lastQuickSlot = p.slot;
        gaps[gapCount++] = gap;
        if (gapCount < gaps.length) {
            return;
        }
        gapCount = 0;
        double mean = mean(gaps), dev = deviation(gaps, mean);
        CheckConfig c = d.config(CheckType.STEALER_A);
        if (mean > 25 && dev < c.pick(3, 6, 9)) {
            if (++stealBuffer >= 2) {
                d.flag(CheckType.STEALER_A, 1, String.format(Locale.ROOT, "aralik=%.0f ms sapma=%.1f ms", mean, dev));
            }
        } else {
            stealBuffer = Math.max(0, stealBuffer - 0.5);
        }
    }

    /** Envanter tiklamasi vurusla ayni anda mi geldi (arada menu kapatilmadan). */
    boolean clickedAt(long time) {
        return clickTime != 0 && time - clickTime < 8_000_000L;
    }

    /** Sunucunun actigi menu istemciye kesin ulasti ve henuz kapanmadi. */
    boolean menuOpen() {
        return containerOpen && d.acked >= containerSeq && !d.legacy;
    }

    /** Hareket kontrol edilmeden gecildiginde (arac, yaratici mod, isinlanma) bekleyen tiklama unutulur. */
    void skipMove() {
        clicked = false;
    }

    void onClose() {
        clickTime = 0;
        containerOpen = false;
        containerSeq = Integer.MAX_VALUE;
    }

    public void containerOpened() {
        containerOpen = true;
        containerSeq = d.net.sent + 5;
        openBuffer = 0;
    }

    public void containerClosed() {
        onClose();
    }

    void afterMove(MoveResult r, Pkt p) {
        boolean steady = d.gliding.max() == 0 && r.mode == Mode.NORMAL && r.wasGround && d.move.ground && !r.nearWall && !r.nearDynamic && r.friction == 0.6
                && r.knocksUsed == 0 && r.total() < 0.004 && !d.movement.hidden() && p.hasPos && !r.webNear && !r.waterNear;
        if (clicked) {
            clicked = false;
            if (steady && r.input > 0.5 || r.jumped && r.wasGround && r.total() < 0.004 && r.dy > 0.3) {
                CheckConfig c = d.config(CheckType.INVMOVE_A);
                if (++moveBuffer >= c.pick(6, 3, 2)) {
                    moveBuffer *= 0.6;
                    if (d.flag(CheckType.INVMOVE_A, 1, String.format(Locale.ROOT, "tiklarken yurume girdi=%.0f%%", r.input * 100))) {
                        d.player.closeInventory();
                    }
                }
            } else if (steady) {
                moveBuffer = Math.max(0, moveBuffer - 1);
            }
        }
        if (containerOpen && d.acked >= containerSeq && steady) {
            if (r.input > 0.5) {
                CheckConfig c = d.config(CheckType.INVMOVE_A);
                if (++openBuffer >= c.pick(24, 12, 8)) {
                    openBuffer *= 0.5;
                    if (d.flag(CheckType.INVMOVE_A, 1, String.format(Locale.ROOT, "menu acikken yurume girdi=%.0f%%", r.input * 100))) {
                        d.player.closeInventory();
                    }
                }
            } else {
                openBuffer = Math.max(0, openBuffer - 2);
            }
        }
    }

    // ------------------------------------------------------------------ gizli fisek

    void client(int version) {
        rockets.client(version, Compat.versionHidden());
    }

    /**
     * Suzulen oyuncu fisek kullandi.
     *
     * @return gizli fisek hilesi az once goruldu, bu fisek de engellenmeli mi
     */
    public boolean rocketUsed(boolean offHand) {
        rocketsSince++;
        rockets.rocket(offHand, System.nanoTime());
        return d.serverTick < rocketsBlocked && !d.bypassed();
    }

    private void hiddenRocket(RocketSwap.Hit h) {
        if (d.legacy || d.bypassed()) {
            return;
        }
        if (!h.same) {
            // Araya normal hizda bir kullanim girdiyse bastan sayilir
            quick = rocketsSince > 1 ? 1 : quick + 1;
            rocketsSince = 0;
            if (quick >= d.config(CheckType.ELYTRATARGET_C).pick(8, 6, 5)) {
                quick -= 2;
                d.flag(CheckType.ELYTRATARGET_C, 1, String.format(Locale.ROOT, "%s: ust uste hizli %s, %.0f ms", h.offHand ? "sol el" : "ana el", h.way.text, h.ms));
            }
            return;
        }
        int i = h.offHand ? 1 : 0;
        CheckType t = h.offHand ? CheckType.ELYTRATARGET_B : CheckType.ELYTRATARGET_A;
        hidden[i] = d.now - hiddenAt[i] > 60_000_000_000L ? 1 : hidden[i] + 1;
        hiddenAt[i] = d.now;
        if (hidden[i] >= d.config(t).pick(3, 2, 2)
                && d.flag(t, 1, String.format(Locale.ROOT, "%s: fisek ayni tikte geri alindi, %s, %.1f ms", h.offHand ? "sol el" : "ana el", h.way.text, h.ms))) {
            rocketsBlocked = d.serverTick + 60;
        }
    }

    // ------------------------------------------------------------------ totem

    /** Oyuncunun totemi patladi. */
    public void totemPopped() {
        popSeq = d.net.sent + 1;
        popTime = 0;
    }

    private void totemBack(Pkt p) {
        if (popTime == 0) {
            return;
        }
        double ms = (p.time - popTime) / 1.0E6;
        popTime = 0;
        CheckConfig c = d.config(CheckType.AUTOTOTEM_A);
        if (ms < c.pick(60, 95, 130) && !d.bypassed()) {
            if (++totemBuffer >= 2) {
                d.flag(CheckType.AUTOTOTEM_A, 1, String.format(Locale.ROOT, "tepki=%.0f ms", ms));
            }
        } else {
            totemBuffer = Math.max(0, totemBuffer - 1);
        }
    }

    // ------------------------------------------------------------------ baglanti

    void onKeepAlive() {
        lastKeepAlive = System.nanoTime();
    }

    void onAck(Pkt p) {
        if (p.guessed) {
            return;
        }
        anyAck = true;
        rockets.answered();
        if (p.id >= popSeq) {
            popSeq = Integer.MAX_VALUE;
            popTime = p.time;
        }
        if (p.slot > 0) {
            if (++skipBuffer >= d.config(CheckType.TRANSACTION_A).pick(6, 3, 2) && !d.bypassed()) {
                skipBuffer *= 0.6;
                d.flag(CheckType.TRANSACTION_A, 1, "atlanan=" + p.slot);
            }
        } else {
            skipBuffer = Math.max(0, skipBuffer - 0.002);
        }
    }

    void serverTick() {
        d.building.serverTick();
        followSlot();
        if (d.serverTick % 40 != 0 || d.bypassed()) {
            return;
        }
        long now = System.nanoTime();
        long waiting = d.net.oldestWaiting;
        int limit = d.plugin.settings().transactionTimeout;
        // Hic cevap vermemis istemci yalnizca surumu kesin biliniyorsa atilir: vekildeki ViaVersion paketi yutuyor olabilir.
        boolean able = d.net.answered || !Compat.versionHidden() && (d.protocol >= 755 || !ServerVersion.atLeast(1700));
        if (limit > 0 && able && anyAck && Connection.canPing() && waiting != 0 && now - waiting > limit * 1_000_000_000L
                && lastKeepAlive != 0 && now - lastKeepAlive < 20_000_000_000L
                && d.movement.movingSince(waiting, limit * 1_000_000_000L) && d.config(CheckType.TRANSACTION_A).enabled) {
            // Oyuncu hareket etmeyi surduruyor (donmus degil) ama gecikme paketleri bilerek cevaplanmiyor.
            String detail = "cevap yok: " + (now - waiting) / 1_000_000_000L + " sn";
            d.flag(CheckType.TRANSACTION_A, 2, detail);
            if (!d.plugin.settings().onlyAlert) {
                d.plugin.punisher().disconnect(d, CheckType.TRANSACTION_A, d.plugin.messages().text("kick.baglanti"), detail);
            }
            return;
        }
        if (d.serverTick > 1200 && d.transactionPing > 0) {
            int ping = Compat.ping(d.player);
            if (ping > d.transactionPing + 130 && ping > d.transactionPing * 2.2) {
                if (++pingBuffer >= d.config(CheckType.PINGSPOOF_A).pick(30, 15, 8)) {
                    pingBuffer *= 0.6;
                    d.flag(CheckType.PINGSPOOF_A, 1, String.format(Locale.ROOT, "gosterilen=%d gercek=%.0f", ping, d.transactionPing));
                }
            } else {
                pingBuffer = Math.max(0, pingBuffer - 1);
            }
        }
        if (d.sprinting && d.player.getFoodLevel() <= 6 && !d.isExempt() && !d.inVehicle && !d.player.isSwimming()) {
            if (++hungerBuffer >= 3) {
                hungerBuffer = 0;
                if (d.flag(CheckType.SPRINT_B, 1, "aclik=" + d.player.getFoodLevel())) {
                    d.player.setSprinting(false);
                }
            }
        } else {
            hungerBuffer = 0;
        }
    }

    // ------------------------------------------------------------------ XRay

    /** Kirilan her blok: gomulu (yuzu acik olmayan) degerli maden damarlarinin kazilan tasa orani. */
    public void blockMined(Block b) {
        if (d.bypassed() || d.flightAllowed) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - mineWindow > 45 * 60_000L) {
            mineWindow = now;
            stone = 0;
            veins = 0;
        }
        String n = b.getType().name();
        // Yalnizca tas sayilan derinlikteki madenler: dagda zumrut kazan oyuncunun orani olculemez
        boolean deep = b.getY() < 40;
        boolean diamond = deep && n.endsWith("DIAMOND_ORE"), debris = deep && n.equals("ANCIENT_DEBRIS"), emerald = deep && n.endsWith("EMERALD_ORE");
        if (!diamond && !debris && !emerald) {
            if (deep && b.getType().isOccluding() && !n.contains("GRAVEL") && !n.contains("SAND") && !n.contains("DIRT")) {
                stone++;
            }
            return;
        }
        Location l = b.getLocation();
        if (lastVein != null && lastVeinType == b.getType() && lastVein.getWorld() == l.getWorld() && lastVein.distanceSquared(l) < 64) {
            lastVein = l;
            return;
        }
        lastVein = l;
        lastVeinType = b.getType();
        if (exposed(b)) {
            return;
        }
        veins++;
        double rate = 100.0 * veins / Math.max(1, stone);
        CheckConfig c = d.config(CheckType.XRAY_A);
        if (veins >= c.pick(9, 6, 5) && rate > c.pick(4.5, 3.0, 2.2)) {
            d.flag(CheckType.XRAY_A, 1, String.format(Locale.ROOT, "gomulu-damar=%d kazilan=%d oran=%%%.1f", veins, stone, rate));
        }
    }

    /** Oyuncunun kendi actigi tek yuz disinda havaya bakan yuzu var mi (magarada gorunen maden). */
    private static boolean exposed(Block b) {
        int open = 0;
        for (BlockFace f : FACES) {
            if (!b.getRelative(f).getType().isOccluding()) {
                open++;
            }
        }
        return open > 1;
    }

    // ------------------------------------------------------------------ olta

    public void bite() {
        biteTime = System.nanoTime();
    }

    public void reeled() {
        if (biteTime == 0 || d.bypassed()) {
            return;
        }
        double ms = (System.nanoTime() - biteTime) / 1.0E6 - Math.max(0, d.transactionPing);
        biteTime = 0;
        if (ms > 3000) {
            return;
        }
        reels[reelCount++ % reels.length] = ms;
        if (reelCount < reels.length) {
            return;
        }
        double mean = mean(reels), dev = deviation(reels, mean);
        CheckConfig c = d.config(CheckType.AUTOFISH_A);
        if (mean < c.pick(60, 110, 140) || dev < c.pick(12, 25, 32)) {
            if (++fishBuffer >= 3) {
                d.flag(CheckType.AUTOFISH_A, 1, String.format(Locale.ROOT, "tepki=%.0f ms sapma=%.0f ms", mean, dev));
            }
        } else {
            fishBuffer = Math.max(0, fishBuffer - 1);
        }
    }

    private static double mean(double[] v) {
        double s = 0;
        for (double x : v) {
            s += x;
        }
        return s / v.length;
    }

    private static double deviation(double[] v, double mean) {
        double s = 0;
        for (double x : v) {
            s += (x - mean) * (x - mean);
        }
        return Math.sqrt(s / v.length);
    }

    /** Koruma duzeyi degisti: eski duzeyin toleransiyla biriken sapmalar yenisinde isaret uretmemeli. */
    void calm() {
        hidden[0] = hidden[1] = quick = 0;
        moveBuffer = 0;
        openBuffer = 0;
        repeatBuffer = 0;
        hungerBuffer = 0;
        stealBuffer = 0;
        totemBuffer = 0;
        skipBuffer = 0;
        pingBuffer = 0;
        fishBuffer = 0;
    }
}
