package org.jestron.roseac.net;

import org.jestron.roseac.net.Pkt.Type;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Sunucunun paket nesnelerini okur. Paket turu sinif adindan (Spigot ya da Mojang adlandirmasi), icerik ise alan
 * turu ve sirasindan bulunur; bu yuzden surume ozel sinif gerekmez.
 */
public final class PacketReader {

    @FunctionalInterface
    interface Reader {
        Pkt read(Object packet) throws ReflectiveOperationException;
    }

    private static final Reader NONE = p -> null;
    /** Paket demeti (1.19.4+): icindekiler tek tek okunur. */
    private static final Reader BUNDLE = p -> null;
    /** Her varlik icin her izleyene giden paketler: kimin oldugu nesne olusturmadan once bakilir. */
    private static final Reader VELOCITY = PacketReader::velocity;
    private static final Reader ENTITY_MOVE = PacketReader::entityMove;
    private static final Reader ENTITY_POS = PacketReader::entityPos;
    private static final Map<String, Reader> NAMES = new HashMap<>();
    private static final Map<Class<?>, Method> ACTION_TYPES = new HashMap<>();
    private static final ClassValue<Reader> CACHE = new ClassValue<Reader>() {
        @Override
        protected Reader computeValue(Class<?> type) {
            return resolve(type);
        }
    };

    static {
        // Istemciden gelenler
        put(PacketReader::move, "PacketPlayInFlying", "ServerboundMovePlayerPacket");
        put(PacketReader::useEntity, "PacketPlayInUseEntity", "ServerboundInteractPacket");
        put(p -> withId(Type.ATTACK, p), "ServerboundAttackPacket");
        put(p -> new Pkt(Type.SWING), "PacketPlayInArmAnimation", "ServerboundSwingPacket");
        put(p -> withId(Type.SLOT, p), "PacketPlayInHeldItemSlot", "ServerboundSetCarriedItemPacket");
        put(PacketReader::dig, "PacketPlayInBlockDig", "ServerboundPlayerActionPacket");
        put(PacketReader::place, "PacketPlayInUseItem", "ServerboundUseItemOnPacket");
        put(PacketReader::use, "PacketPlayInBlockPlace", "ServerboundUseItemPacket");
        put(PacketReader::action, "PacketPlayInEntityAction", "ServerboundPlayerCommandPacket");
        put(PacketReader::abilities, "PacketPlayInAbilities", "ServerboundPlayerAbilitiesPacket");
        put(PacketReader::input, "PacketPlayInSteerVehicle", "ServerboundPlayerInputPacket");
        put(p -> withId(Type.TELEPORT_ACK, p), "PacketPlayInTeleportAccept", "ServerboundAcceptTeleportationPacket");
        put(p -> withId(Type.ACK, p), "ServerboundPongPacket");
        put(PacketReader::transaction, "PacketPlayInTransaction");
        put(p -> new Pkt(Type.KEEPALIVE), "PacketPlayInKeepAlive", "ServerboundKeepAlivePacket");
        put(PacketReader::click, "PacketPlayInWindowClick", "ServerboundContainerClickPacket");
        put(p -> withId(Type.CLOSE, p), "PacketPlayInCloseWindow", "ServerboundContainerClosePacket");
        put(p -> new Pkt(Type.TICK_END), "ServerboundClientTickEndPacket");
        put(PacketReader::vehicle, "PacketPlayInVehicleMove", "ServerboundMoveVehiclePacket");
        // Istemciye gidenler
        put(BUNDLE, "ClientboundBundlePacket");
        put(VELOCITY, "PacketPlayOutEntityVelocity", "ClientboundSetEntityMotionPacket");
        put(PacketReader::explosion, "PacketPlayOutExplosion", "ClientboundExplodePacket");
        put(PacketReader::position, "PacketPlayOutPosition", "ClientboundPlayerPositionPacket");
        put(p -> new Pkt(Type.O_LOOK), "ClientboundPlayerRotationPacket", "PacketPlayOutLookAt", "ClientboundPlayerLookAtPacket");
        put(ENTITY_MOVE, "PacketPlayOutEntity", "ClientboundMoveEntityPacket");
        put(ENTITY_POS, "PacketPlayOutEntityTeleport", "ClientboundTeleportEntityPacket", "ClientboundEntityPositionSyncPacket",
                "PacketPlayOutNamedEntitySpawn", "ClientboundAddPlayerPacket", "PacketPlayOutSpawnEntity", "ClientboundAddEntityPacket");
        put(PacketReader::block, "PacketPlayOutBlockChange", "ClientboundBlockUpdatePacket");
        put(PacketReader::blocks, "PacketPlayOutMultiBlockChange", "ClientboundSectionBlocksUpdatePacket");
    }

    private PacketReader() {
    }

    private static void put(Reader r, String... names) {
        for (String n : names) {
            NAMES.put(n, r);
        }
    }

    private static Reader resolve(Class<?> type) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            Reader r = NAMES.get(c.getSimpleName());
            if (r == null && c.getEnclosingClass() != null) {
                r = NAMES.get(c.getEnclosingClass().getSimpleName());
            }
            if (r != null) {
                return r;
            }
        }
        return NONE;
    }

    /** @return paket ilgilendirmiyorsa null */
    public static Pkt read(Object packet) throws ReflectiveOperationException {
        return CACHE.get(packet.getClass()).read(packet);
    }

    /**
     * Istemciye giden paket. Canlilarin ve baskalarinin hareketi okunmadan gecilir: kalabalik dunyada giden paketlerin cogu budur.
     *
     * @param self    baglantinin sahibi
     * @param players izlenen varliklar
     * @return ilgilendirmiyorsa null
     */
    public static Pkt sent(Object packet, int self, Set<Integer> players) throws ReflectiveOperationException {
        Reader r = CACHE.get(packet.getClass());
        if (r == NONE) {
            return null;
        }
        if (r == VELOCITY || r == ENTITY_MOVE || r == ENTITY_POS) {
            Field[] ints = Fields.of(packet).ints;
            int id = ints.length == 0 ? 0 : ints[0].getInt(packet);
            if (r == VELOCITY ? id != self : id == self || !players.contains(id)) {
                return null;
            }
        }
        return r.read(packet);
    }

    /** Paket demetinin icindekiler (1.19.4+); demet degilse null. */
    public static Iterable<?> bundle(Object packet) throws ReflectiveOperationException {
        if (CACHE.get(packet.getClass()) != BUNDLE) {
            return null;
        }
        for (Field f : Fields.of(packet).objects) {
            if (Iterable.class.isAssignableFrom(f.getType())) {
                return (Iterable<?>) f.get(packet);
            }
        }
        return java.util.Collections.emptyList();
    }

    private static Pkt withId(Type t, Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(t);
        Fields f = Fields.of(p);
        if (f.ints.length > 0) {
            k.id = f.ints[0].getInt(p);
        }
        return k;
    }

    private static Pkt move(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.MOVE);
        Fields f = Fields.of(p);
        int n = f.booleans.length;
        k.ground = f.booleans[0].getBoolean(p);
        k.hasPos = f.booleans[n - 2].getBoolean(p);
        k.hasRot = f.booleans[n - 1].getBoolean(p);
        if (k.hasPos) {
            k.x = f.doubles[0].getDouble(p);
            k.y = f.doubles[1].getDouble(p);
            k.z = f.doubles[2].getDouble(p);
        }
        if (k.hasRot) {
            k.yaw = f.floats[0].getFloat(p);
            k.pitch = f.floats[1].getFloat(p);
        }
        return k;
    }

    private static Pkt vehicle(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.VEHICLE);
        readPosition(k, p);
        return k;
    }

    private static boolean readPosition(Pkt k, Object p) throws ReflectiveOperationException {
        Fields f = Fields.of(p);
        if (f.doubles.length >= 3) {
            k.x = f.doubles[0].getDouble(p);
            k.y = f.doubles[1].getDouble(p);
            k.z = f.doubles[2].getDouble(p);
            return true;
        }
        for (Field o : f.objects) {
            Object v = o.get(p);
            if (Fields.isVec(v)) {
                return readPosition(k, v);
            }
            // 1.21.2+: PositionMoveRotation(position, deltaMovement, yRot, xRot)
            if (v != null && !(v instanceof Collection) && Fields.of(v).floats.length == 2 && Fields.of(v).objects.length == 2) {
                Object pos = Fields.of(v).objects[0].get(v);
                if (Fields.isVec(pos)) {
                    return readPosition(k, pos);
                }
            }
        }
        return false;
    }

    private static Pkt useEntity(Object p) throws ReflectiveOperationException {
        Fields f = Fields.of(p);
        String action = "";
        for (Field o : f.objects) {
            Object v = o.get(p);
            if (v == null) {
                continue;
            }
            if (v instanceof Enum) {
                String n = ((Enum<?>) v).name();
                if (n.equals("ATTACK") || n.startsWith("INTERACT")) {
                    action = n;
                    break;
                }
                continue;
            }
            Method m = actionType(v.getClass());
            if (m != null) {
                action = ((Enum<?>) m.invoke(v)).name();
                break;
            }
        }
        Pkt k = new Pkt(action.equals("ATTACK") ? Type.ATTACK : Type.INTERACT);
        k.id = f.ints[0].getInt(p);
        return k;
    }

    private static synchronized Method actionType(Class<?> c) {
        if (ACTION_TYPES.containsKey(c)) {
            return ACTION_TYPES.get(c);
        }
        Method found = null;
        for (Class<?> x = c; x != null && x != Object.class && found == null; x = x.getSuperclass()) {
            for (Method m : x.getDeclaredMethods()) {
                if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) {
                    m.setAccessible(true);
                    found = m;
                    break;
                }
            }
        }
        ACTION_TYPES.put(c, found);
        return found;
    }

    private static Pkt dig(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.DIG);
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (v instanceof Enum) {
                int face = face(((Enum<?>) v).name());
                if (face >= 0) {
                    k.face = face;
                } else {
                    k.name = ((Enum<?>) v).name();
                }
            } else if (Fields.isPos(v)) {
                readPos(k, v);
            }
        }
        return k;
    }

    private static void readPos(Pkt k, Object pos) throws ReflectiveOperationException {
        Fields f = Fields.of(pos);
        k.bx = f.ints[0].getInt(pos);
        k.by = f.ints[1].getInt(pos);
        k.bz = f.ints[2].getInt(pos);
    }

    private static int face(String name) {
        switch (name) {
            case "DOWN":
                return 0;
            case "UP":
                return 1;
            case "NORTH":
                return 2;
            case "SOUTH":
                return 3;
            case "WEST":
                return 4;
            case "EAST":
                return 5;
            default:
                return -1;
        }
    }

    private static Pkt place(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.PLACE);
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (v instanceof Enum) {
                k.offHand = ((Enum<?>) v).name().equals("OFF_HAND");
            } else if (v != null) {
                for (Field h : Fields.of(v).objects) {
                    Object x = h.get(v);
                    if (x instanceof Enum) {
                        k.face = face(((Enum<?>) x).name());
                    } else if (Fields.isPos(x)) {
                        readPos(k, x);
                    } else if (Fields.isVec(x)) {
                        readPosition(k, x);
                    }
                }
            }
        }
        return k.face < 0 ? null : k;
    }

    private static Pkt use(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.USE);
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (v instanceof Enum) {
                k.offHand = ((Enum<?>) v).name().equals("OFF_HAND");
            }
        }
        return k;
    }

    private static Pkt action(Object p) throws ReflectiveOperationException {
        Pkt k = withId(Type.ACTION, p);
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (v instanceof Enum) {
                k.name = ((Enum<?>) v).name();
            }
        }
        return k;
    }

    private static Pkt abilities(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.ABILITIES);
        Fields f = Fields.of(p);
        // 1.16+ yalnizca ucma durumunu tasir
        k.flag = f.booleans[f.booleans.length > 1 ? 1 : 0].getBoolean(p);
        return k;
    }

    private static Pkt input(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.INPUT);
        Fields f = Fields.of(p);
        for (Field o : f.objects) {
            Object v = o.get(p);
            if (v != null && Fields.of(v).booleans.length == 7) {
                Fields g = Fields.of(v);
                k.input = new boolean[7];
                for (int i = 0; i < 7; i++) {
                    k.input[i] = g.booleans[i].getBoolean(v);
                }
            }
        }
        return k;
    }

    private static Pkt transaction(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.ACK);
        Fields f = Fields.of(p);
        k.slot = f.ints[0].getInt(p);
        k.id = f.shorts[0].getShort(p);
        return k;
    }

    private static Pkt click(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.CLICK);
        Fields f = Fields.of(p);
        k.id = f.ints[0].getInt(p);
        if (f.shorts.length > 0 && f.bytes.length > 0) {
            // 1.21.5+: kapsayici, durum, short yuva, byte dugme
            k.slot = f.shorts[0].getShort(p);
            k.button = f.bytes[0].getByte(p);
        } else if (f.ints.length >= 4) {
            k.slot = f.ints[2].getInt(p);
            k.button = f.ints[3].getInt(p);
        } else {
            k.slot = f.ints[1].getInt(p);
            k.button = f.ints[2].getInt(p);
        }
        for (Field o : f.objects) {
            Object v = o.get(p);
            if (v instanceof Enum) {
                k.name = ((Enum<?>) v).name();
            }
        }
        return k;
    }

    // ------------------------------------------------------------------ giden paketler

    private static Pkt velocity(Object p) throws ReflectiveOperationException {
        Pkt k = withId(Type.O_VELOCITY, p);
        Fields f = Fields.of(p);
        if (f.ints.length >= 4) {
            k.x = f.ints[1].getInt(p) / 8000.0;
            k.y = f.ints[2].getInt(p) / 8000.0;
            k.z = f.ints[3].getInt(p) / 8000.0;
            return k;
        }
        return readPosition(k, p) ? k : null;
    }

    private static Pkt explosion(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.O_EXPLOSION);
        Fields f = Fields.of(p);
        if (f.floats.length >= 4) {
            k.x = f.floats[1].getFloat(p);
            k.y = f.floats[2].getFloat(p);
            k.z = f.floats[3].getFloat(p);
            return k;
        }
        for (Field o : f.objects) {
            if (o.getType() != Optional.class) {
                continue;
            }
            boolean vec = o.getGenericType() instanceof ParameterizedType;
            Object v = ((Optional<?>) o.get(p)).orElse(null);
            if (vec && Fields.isVec(v)) {
                readPosition(k, v);
                return k;
            }
        }
        return null;
    }

    private static Pkt position(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.O_POSITION);
        k.hasPos = readPosition(k, p);
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (v instanceof Set) {
                k.flag = relative((Set<?>) v);
            }
        }
        return k;
    }

    /** Konum mutlak mi goreli mi; bakis ve hiz bayraklari (DELTA_X, Y_ROT ...) onemsizdir. */
    private static boolean relative(Set<?> flags) {
        if (flags != null) {
            for (Object f : flags) {
                String n = f instanceof Enum ? ((Enum<?>) f).name() : "";
                if (n.equals("X") || n.equals("Y") || n.equals("Z")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Pkt entityMove(Object p) throws ReflectiveOperationException {
        Fields f = Fields.of(p);
        if (f.shorts.length < 3) {
            return null;
        }
        short x = f.shorts[0].getShort(p), y = f.shorts[1].getShort(p), z = f.shorts[2].getShort(p);
        if (x == 0 && y == 0 && z == 0) {
            return null;
        }
        Pkt k = withId(Type.O_ENTITY_MOVE, p);
        k.x = x / 4096.0;
        k.y = y / 4096.0;
        k.z = z / 4096.0;
        return k;
    }

    private static Pkt entityPos(Object p) throws ReflectiveOperationException {
        Pkt k = withId(Type.O_ENTITY_POS, p);
        k.hasPos = readPosition(k, p);
        for (Field o : Fields.of(p).objects) {
            if (Set.class.isAssignableFrom(o.getType())) {
                k.flag = relative((Set<?>) o.get(p));
            }
        }
        return k.hasPos ? k : null;
    }

    private static Pkt block(Object p) throws ReflectiveOperationException {
        Pkt k = null;
        Object state = null;
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (Fields.isPos(v)) {
                k = new Pkt(Type.O_BLOCK);
                readPos(k, v);
            } else if (v != null) {
                state = v;
            }
        }
        if (k != null && state != null) {
            k.states = new Object[]{state};
        }
        return k;
    }

    private static Pkt blocks(Object p) throws ReflectiveOperationException {
        Pkt k = new Pkt(Type.O_BLOCKS);
        boolean pos = false;
        for (Field o : Fields.of(p).objects) {
            Object v = o.get(p);
            if (Fields.isPos(v)) {
                readPos(k, v);
                pos = true;
            } else if (v instanceof short[]) {
                k.cells = (short[]) v;
            } else if (v instanceof Object[]) {
                k.states = (Object[]) v;
            }
        }
        return pos && k.cells != null ? k : null;
    }

    /** Oyunun blok durumundan ad: Block{minecraft:stone}[...] -> stone. Taninmazsa null. */
    public static String blockName(Object state) {
        String s = String.valueOf(state);
        int a = s.indexOf('{'), b = s.indexOf('}');
        if (a < 0 || b < a) {
            return null;
        }
        String n = s.substring(a + 1, b);
        return n.substring(n.indexOf(':') + 1);
    }
}
