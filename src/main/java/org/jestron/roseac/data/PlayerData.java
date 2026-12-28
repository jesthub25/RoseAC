package org.jestron.roseac.data;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.ItemStack;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.listener.OffHandListener;
import org.jestron.roseac.net.Connection;
import org.jestron.roseac.net.PacketReader;
import org.jestron.roseac.net.Pkt;
import org.jestron.roseac.physics.MoveState;
import org.jestron.roseac.world.BukkitWorldView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;

/** Bir oyuncu hakkinda bilinen her sey. Yalnizca oyuncunun kendi is parcaciginda (normal sunucuda ana) kullanilir. */
public final class PlayerData {

    /** -Droseac.olcum=true: /roseac durum surenin nereye gittigini de yazar (gelistirme). */
    private static final boolean MEASURE = Boolean.getBoolean("roseac.olcum");
    private static final LongAdder[] SPENT = {new LongAdder(), new LongAdder(), new LongAdder(), new LongAdder(), new LongAdder(), new LongAdder()};

    public final RoseAC plugin;
    public final Player player;
    public final UUID id;
    public final String name;
    public final Connection net;
    public final BukkitWorldView view = new BukkitWorldView();
    public final MoveState move = new MoveState();

    public final Movement movement;
    public final Combat combat;
    public final Building building;
    public final Misc misc;

    public final double[] vl = new double[CheckType.ALL.length];
    public final int[] flags = new int[CheckType.ALL.length];
    public final long[] lastAlert = new long[CheckType.ALL.length];
    public final int[] muted = new int[CheckType.ALL.length];

    /** Istemcinin protokol numarasi. */
    public int protocol;
    public boolean bedrock;
    /** 1.18.1 ve alti: 0.03 bloktan kucuk hareketler gonderilmez. */
    public boolean coarse;
    /** 1.8 istemci: farkli isabet kutusu ve paket sirasi. */
    public boolean legacy;
    public String brand;

    public long joined = System.currentTimeMillis();
    /** Son hile kontrolu onerisi. */
    public long suggested;
    public int serverTick;
    public int clientTick;
    public int acked;
    /** Islenen paketin varis ani. */
    public long now = System.nanoTime();
    public double transactionPing = -1;

    // Istemcinin bildirdigi durumlar
    public boolean sprinting;
    public boolean sneaking;
    public int sprintOn;
    public int sprintOff;
    public int sneakOn;
    public int sneakOff;
    public int slot = -1;

    // Sunucudan orneklenen durumlar
    public final Lagged walkSpeed = new Lagged(0.1);
    public final Lagged jumpAmplifier = new Lagged(0);
    public final Lagged jumpPower = new Lagged(0.42f);
    public final Lagged levitation = new Lagged(0);
    public final Lagged slowFalling = new Lagged(0);
    public final Lagged dolphin = new Lagged(0);
    public final Lagged weaving = new Lagged(0);
    public final Lagged gravity = new Lagged(0.08);
    public final Lagged step = new Lagged(0.6);
    public final Lagged strider = new Lagged(0);
    public final Lagged sneakSpeed = new Lagged(0.3);
    public final Lagged gliding = new Lagged(0);
    public final Lagged height = new Lagged(1.8);
    public final Lagged serverSprint = new Lagged(0);
    public double width = 0.6;
    /** Boyut niteligi (1.20.5+); goz yuksekligini etkiler. */
    public double scale = 1;
    public boolean flightAllowed;
    public boolean inVehicle;
    public int handRaised;
    /** Surunme, yuzme, mizrak donusu: goz yere yakin. Son goruldugu tik + gecikme payi. */
    int lowPose = -1;
    public boolean handSlows;
    /** Oyuncuyu iten havai fiseklerin en gec bitecegi tikler. */
    private final int[] rockets = new int[10];

    private int exemptSeq;
    private int exemptTicks;
    private int exemptUntil;
    /** Yonetici muafiyeti (ms). */
    public long bypassUntil;
    private boolean bypass;
    private int bypassTick = -100;

    /** Istemcide sunucudakinden farkli olabilecek blok. */
    private static final class Doubt {
        final int x;
        final int y;
        final int z;
        int untilSeq;
        int untilTick;
        /** Istemciye en son gosterilen blok; bilinmiyorsa null. */
        String shown;

        Doubt(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    private final List<Doubt> doubts = new ArrayList<>();
    public final Map<Integer, Tracked> tracked = new HashMap<>();

    private final Queue<Integer> forgotten = new ConcurrentLinkedQueue<>();

    public Location safe;
    public Location lastGood;
    public int lastSetback = -100;
    public boolean closed;
    /** Yasakli eklenti kanali bu oturumda bir kez isaretlenir. */
    public boolean channelSeen;
    public boolean frozen;
    /** Sol el yasagi en son ne zaman hatirlatildi (ms). */
    public long offHandTold;
    public Location frozenAt;
    /** Hile kontrolunde: isaretlenmez, kendiliginden ceza almaz. */
    public volatile boolean controlled;
    public Sched.Task task;
    private volatile boolean calm;

    public PlayerData(RoseAC plugin, Player player, Connection net) {
        this.plugin = plugin;
        this.player = player;
        this.id = player.getUniqueId();
        this.name = player.getName();
        this.net = net;
        this.movement = new Movement(this);
        this.combat = new Combat(this);
        this.building = new Building(this);
        this.misc = new Misc(this);
        Location l = player.getLocation();
        view.world(l.getWorld());
        move.teleport(l.getX(), l.getY(), l.getZ());
        move.yaw = move.lastYaw = l.getYaw();
        move.pitch = move.lastPitch = l.getPitch();
        client(Compat.protocol(id));
        bedrock = Compat.bedrock(player);
        safe = l.clone();
        lastGood = l.clone();
        exempt(plugin.settings().joinGrace);
        movement.arrived();
    }

    public void client(int version) {
        protocol = version;
        coarse = version < 758 || Compat.versionHidden();
        legacy = version < 107;
        misc.client(version);
    }

    // ------------------------------------------------------------------ tik

    /** Sunucu tikinde bir kez. */
    public void tick() {
        if (closed || !player.isOnline()) {
            return;
        }
        serverTick++;
        view.tick(serverTick);
        if (calm) {
            calm = false;
            movement.calm();
            combat.calm();
            building.calm();
            misc.calm();
        }
        net.entityId = player.getEntityId();
        long a = MEASURE ? System.nanoTime() : 0;
        sample();
        long b = MEASURE ? System.nanoTime() : 0;
        if (Sched.FOLIA) {
            net.tick();
        }
        long c = MEASURE ? System.nanoTime() : 0;
        drain();
        if (MEASURE) {
            long e = System.nanoTime();
            SPENT[0].add(b - a);
            SPENT[1].add(c - b);
            SPENT[2].add(e - c);
            SPENT[3].increment();
        }
        misc.serverTick();
        movement.serverTick();
        Integer gone;
        while ((gone = forgotten.poll()) != null) {
            tracked.remove(gone);
        }
        if (serverTick % 20 == 0) {
            second();
        }
    }

    /** Oyuncu ve tik basina ortalama sureler (mikrosaniye); olcum kapaliysa null. */
    public static String measured() {
        double n = Math.max(1, SPENT[3].sum()) * 1000.0;
        return !MEASURE ? null : String.format(java.util.Locale.ROOT, "olcum: ornek=%.2f ping=%.2f paket=%.2f us/oyuncu/tik, hareket=%.2f us/adet",
                SPENT[0].sum() / n, SPENT[1].sum() / n, SPENT[2].sum() / n, SPENT[4].sum() / 1000.0 / Math.max(1, SPENT[5].sum()));
    }

    private void second() {
        net.serverPing = Math.max(0, Compat.ping(player));
        OffHandListener.sweep(plugin, this);
        for (CheckType t : CheckType.ALL) {
            int i = t.ordinal();
            if (vl[i] > 0) {
                vl[i] = Math.max(0, vl[i] - plugin.checks().get(t).decay / 60.0);
            }
        }
        if (serverTick % 100 == 0) {
            int v = Compat.protocol(id);
            if (v != protocol && !(legacy && Compat.versionHidden())) {
                client(v);
            }
        }
    }

    /** Bir sonraki tikte birikimler sifirlanir (oyuncunun kendi is parcaciginda). */
    public void calm() {
        calm = true;
    }

    public void drain() {
        Pkt p;
        while ((p = net.queue.poll()) != null) {
            process(p);
        }
    }

    /**
     * Sunucunun su an isledigi pakete kadar olanlari isler; boylece olay aninda karar verilebilir.
     *
     * @return eslesen paket bulundu mu
     */
    public boolean drainUntil(Pkt.Type type, int key, int by, int bz) {
        boolean found = false;
        for (Pkt p : net.queue) {
            if (matches(p, type, key, by, bz)) {
                found = true;
                break;
            }
        }
        if (!found) {
            return false;
        }
        Pkt p;
        while ((p = net.queue.poll()) != null) {
            process(p);
            if (matches(p, type, key, by, bz)) {
                return true;
            }
        }
        return true;
    }

    private static boolean matches(Pkt p, Pkt.Type type, int key, int by, int bz) {
        if (p.type != type) {
            return false;
        }
        return type == Pkt.Type.ATTACK ? p.id == key : p.bx == key && p.by == by && p.bz == bz;
    }

    private void process(Pkt p) {
        acked = p.acked;
        now = p.time;
        switch (p.type) {
            case MOVE: {
                misc.rockets.move(p.hasPos && p.hasRot && protocol >= 755 && p.x == move.x && p.y == move.y && p.z == move.z);
                long a = MEASURE ? System.nanoTime() : 0;
                movement.onMove(p);
                if (MEASURE) {
                    SPENT[4].add(System.nanoTime() - a);
                    SPENT[5].increment();
                }
                break;
            }
            case TELEPORT_ACK:
                movement.onTeleportAck();
                break;
            case O_POSITION:
                movement.onTeleport(p);
                combat.turned();
                break;
            case O_LOOK:
                combat.turned();
                break;
            case ACK:
                if (!p.guessed) {
                    transactionPing = transactionPing < 0 ? p.latency : transactionPing * 0.9 + p.latency * 0.1;
                }
                movement.onAck(p);
                misc.onAck(p);
                break;
            case O_VELOCITY:
                movement.onVelocity(p, true);
                break;
            case O_EXPLOSION:
                movement.onVelocity(p, false);
                break;
            case O_ENTITY_MOVE: {
                Tracked t = tracked.get(p.id);
                if (t != null) {
                    t.relative(p.x, p.y, p.z, p.sent);
                }
                break;
            }
            case O_ENTITY_POS: {
                Tracked t = tracked.computeIfAbsent(p.id, k -> new Tracked());
                if (p.flag) {
                    t.lose();
                } else {
                    t.absolute(p.x, p.y, p.z, p.sent);
                }
                break;
            }
            case O_BLOCK:
                shown(p.bx, p.by, p.bz, p.sent + 3, p.states == null ? null : p.states[0]);
                break;
            case O_BLOCKS:
                for (int i = 0; i < p.cells.length; i++) {
                    short c = p.cells[i];
                    shown((p.bx << 4) + (c >>> 8 & 15), (p.by << 4) + (c & 15), (p.bz << 4) + (c >>> 4 & 15), p.sent + 3,
                            p.states != null && i < p.states.length ? p.states[i] : null);
                }
                break;
            case ATTACK:
                combat.onAttack(p);
                break;
            case SWING:
                combat.onSwing(p);
                break;
            case DIG:
                building.onDig(p);
                misc.onDig(p);
                break;
            case INTERACT:
                combat.rightClick();
                break;
            case PLACE:
                combat.rightClick();
                building.onPlace(p);
                break;
            case USE:
                combat.rightClick();
                misc.onUse(p);
                break;
            case ACTION:
                onAction(p);
                break;
            case INPUT:
                if (p.input != null && protocol >= 771) {
                    sneak(p.input[5]);
                }
                break;
            case SLOT:
                misc.onSlot(p);
                break;
            case ABILITIES:
                misc.onAbilities(p);
                break;
            case CLICK:
                misc.onClick(p);
                break;
            case CLOSE:
                misc.onClose();
                break;
            case TICK_END:
                misc.rockets.tickEnd();
                break;
            case VEHICLE:
                misc.rockets.move(false);
                movement.onVehicle(p);
                break;
            case KEEPALIVE:
                misc.onKeepAlive();
                break;
            case BAD:
                plugin.violations().flag(this, CheckType.BADPACKETS_A, 1, p.name);
                break;
            case FLOOD:
                plugin.violations().flag(this, CheckType.FLOOD_A, 1, "saniyede " + p.id + "+ paket");
                break;
            default:
                break;
        }
    }

    private void onAction(Pkt p) {
        switch (p.name) {
            case "START_SPRINTING":
                misc.repeated(sprinting, "START_SPRINTING");
                sprinting = true;
                sprintOn = clientTick;
                break;
            case "STOP_SPRINTING":
                sprinting = false;
                sprintOff = clientTick;
                break;
            case "PRESS_SHIFT_KEY":
                sneak(true);
                break;
            case "RELEASE_SHIFT_KEY":
                sneak(false);
                break;
            case "START_FALL_FLYING":
                movement.onGlideRequest();
                break;
            default:
                break;
        }
    }

    private void sneak(boolean on) {
        if (on == sneaking) {
            return;
        }
        sneaking = on;
        if (on) {
            sneakOn = clientTick;
        } else {
            sneakOff = clientTick;
        }
    }

    // ------------------------------------------------------------------ ornekleme

    private void sample() {
        int s = net.sent;
        World w = player.getWorld();
        if (w != view.world()) {
            worldChanged(w);
        }
        GameMode g = player.getGameMode();
        boolean fly = g == GameMode.CREATIVE || g == GameMode.SPECTATOR || player.getAllowFlight();
        if (fly) {
            exempt(8);
        }
        flightAllowed = fly;
        boolean ride = player.isInsideVehicle();
        if (ride || player.isDead() || player.isSleeping()) {
            exempt(6);
        }
        inVehicle = ride;
        if (player.isRiptiding()) {
            exempt(25);
        }
        boolean sprint = player.isSprinting();
        serverSprint.set(sprint ? 1 : 0, s);
        double v = Compat.attribute(player, Compat.SPEED, 0.1);
        walkSpeed.set(sprint ? v / 1.3 : v, s);
        jumpAmplifier.set(Compat.amplifier(player, Compat.JUMP_BOOST), s);
        levitation.set(Compat.amplifier(player, Compat.LEVITATION), s);
        slowFalling.set(Compat.amplifier(player, Compat.SLOW_FALLING), s);
        dolphin.set(Compat.amplifier(player, Compat.DOLPHINS_GRACE), s);
        gliding.set(player.isGliding() ? 1 : 0, s);
        height.set(player.getHeight(), s);
        width = player.getWidth();
        if (width < 0.55 && width > 0.1 && player.isSleeping()) {
            width = 0.6;
        }
        if (serverTick % 5 == 0) {
            sampleSlow(s);
        }
        Pose pose = player.getPose();
        if (pose == Pose.SWIMMING || pose == Pose.SPIN_ATTACK || pose == Pose.FALL_FLYING) {
            lowPose = serverTick + 10 + ping() / 50;
        }
        if (player.isHandRaised()) {
            if (handRaised == 0) {
                handSlows = slowsHand();
            }
            handRaised++;
        } else {
            handRaised = 0;
        }
        jumpAmplifier.prune(acked);
        walkSpeed.prune(acked);
        levitation.prune(acked);
        slowFalling.prune(acked);
        dolphin.prune(acked);
        gliding.prune(acked);
        height.prune(acked);
        serverSprint.prune(acked);
        if (!doubts.isEmpty()) {
            for (Iterator<Doubt> it = doubts.iterator(); it.hasNext(); ) {
                Doubt u = it.next();
                if (u.untilSeq > acked || u.untilTick > serverTick) {
                    continue;
                }
                if (u.shown != null && Math.abs(u.x - move.x) < 24 && Math.abs(u.z - move.z) < 24 && view.loaded(u.x, u.z)
                        && !u.shown.equalsIgnoreCase(w.getBlockAt(u.x, u.y, u.z).getType().name())) {
                    // Eklentinin yalnizca bu oyuncuya gosterdigi sahte blok: gosterildigi surece belirsiz kalir.
                    u.untilTick = serverTick + 20;
                    continue;
                }
                it.remove();
            }
        }
    }

    private void sampleSlow(int s) {
        jumpPower.set(Compat.attribute(player, Compat.JUMP, 0.42f), s);
        gravity.set(Compat.attribute(player, Compat.GRAVITY, 0.08), s);
        scale = Compat.attribute(player, Compat.SCALE, 1);
        weaving.set(Compat.amplifier(player, Compat.WEAVING), s);
        weaving.prune(acked);
        step.set(Compat.attribute(player, Compat.STEP, 0.6), s);
        double water = Compat.WATER == null ? Compat.enchantLevel(player.getInventory().getBoots(), Compat.DEPTH_STRIDER)
                : Compat.attribute(player, Compat.WATER, 0) * 3;
        strider.set(water, s);
        double sneakFactor = Compat.SNEAK == null
                ? 0.3 + 0.15 * Compat.enchantLevel(player.getInventory().getLeggings(), Compat.SWIFT_SNEAK)
                : Compat.attribute(player, Compat.SNEAK, 0.3);
        sneakSpeed.set(Math.min(1, sneakFactor), s);
        if (protocol < 766 && (scale != 1 || !jumpPower.steady() || Math.abs(jumpPower.now() - 0.42f) > 1.0E-6 || Math.abs(gravity.now() - 0.08) > 1.0E-9
                || Math.abs(step.now() - 0.6) > 1.0E-6 && ServerVersion.atLeast(2005))) {
            // 1.20.5 oncesi istemci bu nitelikleri tanimaz; sunucuyla ayni hesabi yapamaz.
            exempt(8);
        }
        jumpPower.prune(acked);
        gravity.prune(acked);
        step.prune(acked);
        strider.prune(acked);
        sneakSpeed.prune(acked);
    }

    private boolean slowsHand() {
        return slows(player.getInventory().getItemInMainHand()) || slows(player.getInventory().getItemInOffHand());
    }

    /** Kullanilirken oyuncuyu kesin yavaslatan esyalar. */
    private static boolean slows(ItemStack item) {
        if (item == null) {
            return false;
        }
        switch (item.getType().name()) {
            case "BOW":
            case "CROSSBOW":
            case "SHIELD":
            case "TRIDENT":
            case "POTION":
            case "MILK_BUCKET":
            case "HONEY_BOTTLE":
            case "SPYGLASS":
                return true;
            default:
                return item.getType().isEdible();
        }
    }

    private void worldChanged(World w) {
        view.world(w);
        tracked.clear();
        doubts.clear();
        Location l = player.getLocation();
        move.teleport(l.getX(), l.getY(), l.getZ());
        safe = l.clone();
        lastGood = l.clone();
        movement.reset();
        movement.arrived();
        building.worldChanged();
        respawned();
        exempt(20);
    }

    /** Istemci yeni bir oyuncu nesnesiyle baslar: kosma bilgisi sifirlanir ve yeniden bildirilir. */
    public void respawned() {
        sprinting = false;
        sprintOff = clientTick;
    }

    /** Cikan oyuncunun izini baglantinin kendi sirasinda siler. */
    public void forget(int entity) {
        forgotten.add(entity);
    }

    // ------------------------------------------------------------------ yardimcilar

    /** Istemci su anki sunucu durumunu gorene kadar ve ardindan verilen tik kadar hareket kontrolu yapilmaz. */
    public void exempt(int ticks) {
        exemptSeq = Math.max(exemptSeq, net.sent + 3);
        exemptTicks = Math.max(exemptTicks, ticks);
        // Hareket etmeyen oyuncunun muafiyeti de zamanla biter.
        exemptUntil = Math.max(exemptUntil, serverTick + ticks * 2 + 10);
    }

    /** Hareket paketi basina cagrilir. */
    boolean consumeExempt() {
        if (acked < exemptSeq && Connection.canPing()) {
            return true;
        }
        if (exemptTicks > 0 && serverTick <= exemptUntil) {
            exemptTicks--;
            return true;
        }
        return false;
    }

    public boolean isExempt() {
        return exemptTicks > 0 && serverTick <= exemptUntil || acked < exemptSeq && Connection.canPing();
    }

    /** Blogun istemcideki hali kisa sure bilinmiyor. */
    public void changed(int x, int y, int z, int untilSeq, int ticks) {
        doubt(x, y, z, untilSeq, ticks);
    }

    private void shown(int x, int y, int z, int untilSeq, Object state) {
        Doubt u = doubt(x, y, z, untilSeq, 3);
        if (u != null) {
            u.shown = state == null ? null : PacketReader.blockName(state);
        }
    }

    private Doubt doubt(int x, int y, int z, int untilSeq, int ticks) {
        view.forget(x, y, z);
        if (Math.abs(x - move.x) > 6 || Math.abs(z - move.z) > 6 || Math.abs(y - move.y) > 8) {
            return null;
        }
        Doubt found = null;
        for (Doubt u : doubts) {
            if (u.x == x && u.y == y && u.z == z) {
                found = u;
                break;
            }
        }
        if (found == null) {
            if (doubts.size() > 128) {
                exempt(5);
                return null;
            }
            found = new Doubt(x, y, z);
            doubts.add(found);
        }
        found.untilSeq = Math.max(found.untilSeq, untilSeq);
        found.untilTick = Math.max(found.untilTick, serverTick + ticks);
        return found;
    }

    public boolean isUncertain(int x, int y, int z) {
        for (Doubt u : doubts) {
            if (u.x == x && u.y == y && u.z == z) {
                return true;
            }
        }
        return false;
    }

    void copyUncertain(List<long[]> to) {
        for (Doubt u : doubts) {
            to.add(new long[]{u.x, u.y, u.z});
        }
    }

    /** Hic kontrol edilmeyecek mi (izin, bedrock, gecici muafiyet, kapali dunya). */
    public boolean bypassed() {
        if (serverTick - bypassTick > 20) {
            bypassTick = serverTick;
            bypass = player.hasPermission("roseac.muaf") || bedrock && plugin.settings().skipBedrock
                    || plugin.settings().disabledWorlds.contains(player.getWorld().getName());
        }
        return bypass || controlled || bypassUntil > System.currentTimeMillis();
    }

    public boolean flag(CheckType t, double weight, String detail) {
        movement.flagged();
        return plugin.violations().flag(this, t, weight, detail);
    }

    public CheckConfig config(CheckType t) {
        return plugin.checks().get(t);
    }

    public int ping() {
        int p = Compat.ping(player);
        return p >= 0 ? p : (int) Math.max(0, transactionPing);
    }

    public double totalVl() {
        double sum = 0;
        for (double v : vl) {
            sum += v;
        }
        return sum;
    }

    private boolean pulling;
    private int movedTick = -100;

    /**
     * Oyun, komut ya da baska bir eklenti isinladi: eski yer artik gecerli degildir. Guvenli yer varis noktasi olur, yoksa
     * varistaki ilk sapma oyuncuyu geldigi yere geri goturur, /spawn hic calismamis gibi gorunurdu.
     *
     * @param to varis; oyunun kendi duzeltmesinde null
     */
    public void moved(Location to) {
        if (pulling) {
            return;
        }
        movedTick = serverTick;
        if (to != null && to.getWorld() != null) {
            safe = to.clone();
            lastGood = to.clone();
        }
    }

    /** Suzulurken havai fisek kullanildi. */
    public void rocket(int power) {
        int oldest = 0;
        for (int i = 1; i < rockets.length; i++) {
            if (rockets[i] < rockets[oldest]) {
                oldest = i;
            }
        }
        rockets[oldest] = serverTick + 10 * (power + 1) + 25 + ping() / 50;
    }

    /** Su an itiyor olabilecek havai fisek sayisi. */
    int rockets() {
        int n = 0;
        for (int until : rockets) {
            if (until >= serverTick && until > 0) {
                n++;
            }
        }
        return n;
    }

    /** Oyuncuyu son guvenli konuma ceker. */
    public void setback() {
        setback(false);
    }

    /**
     * @param near suzulme ya da yatay hiz: son bastigi zemin cok geride kalmis olabilir, oyuncu yalnizca sapmadan hemen
     *             onceki yerine cekilir. Ucmada zemine cekilir, yoksa havada asili kalabilirdi.
     */
    void setback(boolean near) {
        if (serverTick - movedTick < 3 || movement.awaiting()) {
            // Baskasinin isinlamasi yolda: eski yere cekmek onu geri alirdi
            return;
        }
        if (serverTick - lastSetback < 2 || !player.isOnline() || player.isDead() || player.isInsideVehicle()) {
            return;
        }
        lastSetback = serverTick;
        movement.pulled();
        Location l = player.getLocation();
        Location to = near ? lastGood : safe;
        if (to == null || to.getWorld() != l.getWorld() || to.distanceSquared(l) > 400) {
            to = lastGood;
        }
        if (to == null || to.getWorld() != l.getWorld()) {
            return;
        }
        if (to.distanceSquared(l) > 400) {
            // Hicbir sapma oyuncuyu 20 bloktan uzaga tasimaz
            to = l;
        }
        to = to.clone();
        to.setYaw(l.getYaw());
        to.setPitch(l.getPitch());
        float fall = player.getFallDistance();
        movement.expectOwnTeleport();
        pulling = true;
        try {
            Compat.teleport(player, to);
        } finally {
            pulling = false;
        }
        player.setFallDistance(fall);
    }
}
