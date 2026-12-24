package org.jestron.roseac.net;

import org.junit.Test;

import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Iki adlandirma (Spigot, Mojang) ve surumler arasi alan farklari. */
public class PacketReaderTest {

    // ------------------------------------------------------------------ 1.16 - 1.20.4 Spigot adlari

    public static class PacketPlayInFlying {
        protected double x;
        protected double y;
        protected double z;
        public float yaw;
        public float pitch;
        protected boolean f;
        public boolean hasPos;
        public boolean hasLook;

        public static class PacketPlayInPosition extends PacketPlayInFlying {
            PacketPlayInPosition(double x, double y, double z, boolean g) {
                this.x = x;
                this.y = y;
                this.z = z;
                this.f = g;
                hasPos = true;
            }
        }
    }

    public enum EnumEntityUseAction { INTERACT, ATTACK, INTERACT_AT }

    public static class PacketPlayInUseEntity {
        private final int a = 7;
        private final EnumEntityUseAction action = EnumEntityUseAction.ATTACK;
        private Object c;
        private Object d;
        private final boolean e = true;
    }

    public static class PacketPlayOutExplosion {
        private final double a = 1;
        private final double b = 2;
        private final double c = 3;
        private final float d = 4;
        private final Object e = new java.util.ArrayList<>();
        private final float f = 0.1f;
        private final float g = 0.2f;
        private final float h = 0.3f;
    }

    // ------------------------------------------------------------------ Mojang adlari, yeni surumler

    public static class Vec3 {
        public static final Vec3 ZERO = new Vec3(0, 0, 0);
        public final double x;
        public final double y;
        public final double z;

        Vec3(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public static class Vec3i {
        private final int x;
        private final int y;
        private final int z;

        Vec3i(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public static class BlockPos extends Vec3i {
        BlockPos(int x, int y, int z) {
            super(x, y, z);
        }
    }

    public enum Direction { DOWN, UP, NORTH, SOUTH, WEST, EAST }

    public enum InteractionHand { MAIN_HAND, OFF_HAND }

    public static class HitResult {
        protected final Vec3 location = new Vec3(5.5, 65, -2.5);
    }

    public static class BlockHitResult extends HitResult {
        private final Direction direction = Direction.UP;
        private final BlockPos blockPos = new BlockPos(5, 64, -3);
        private final boolean miss = false;
        private final boolean inside = false;
        private final boolean worldBorderHit = false;
    }

    public static class ServerboundUseItemOnPacket {
        private final BlockHitResult blockHit = new BlockHitResult();
        private final InteractionHand hand = InteractionHand.OFF_HAND;
        private final int sequence = 3;
    }

    public static class ServerboundMovePlayerPacket {
        protected final double x = 1;
        protected final double y = 2;
        protected final double z = 3;
        protected final float yRot = 4;
        protected final float xRot = 5;
        protected final boolean onGround = true;
        protected final boolean horizontalCollision = true;
        protected final boolean hasPos;
        protected final boolean hasRot;

        ServerboundMovePlayerPacket(boolean p, boolean r) {
            hasPos = p;
            hasRot = r;
        }

        public static class Rot extends ServerboundMovePlayerPacket {
            Rot() {
                super(false, true);
            }
        }
    }

    public interface Action {
        ActionType getType();
    }

    public enum ActionType { INTERACT, ATTACK, INTERACT_AT }

    public static class ServerboundInteractPacket {
        private final int entityId = 42;
        private final Action action = new Action() {
            @Override
            public ActionType getType() {
                return ActionType.ATTACK;
            }
        };
        private final boolean usingSecondaryAction = false;
    }

    public static class ClientboundSetEntityMotionPacket {
        private final int id = 9;
        private final Vec3 movement = new Vec3(0.1, 0.2, 0.3);
    }

    public static class ClientboundExplodePacket {
        private final Vec3 center = new Vec3(9, 9, 9);
        private final float radius = 4;
        private final int blockCount = 2;
        private final Optional<Vec3> playerKnockback = Optional.of(new Vec3(1, 2, 3));
    }

    public static class PositionMoveRotation {
        private final Vec3 position = new Vec3(10, 20, 30);
        private final Vec3 deltaMovement = Vec3.ZERO;
        private final float yRot = 1;
        private final float xRot = 2;
    }

    public static class ClientboundEntityPositionSyncPacket {
        private final int id = 77;
        private final PositionMoveRotation values = new PositionMoveRotation();
        private final boolean onGround = true;
    }

    public static class ClientboundMoveEntityPacket {
        protected final int entityId = 5;
        protected final short xa = 4096;
        protected final short ya = 0;
        protected final short za = -2048;
        protected final byte yRot = 0;
        protected final byte xRot = 0;
        protected final boolean onGround = true;
        protected final boolean hasRot = false;
        protected final boolean hasPos = true;

        public static class Pos extends ClientboundMoveEntityPacket {
        }
    }

    public enum ClickType { PICKUP, QUICK_MOVE }

    public static class ServerboundContainerClickPacket {
        private final int containerId = 3;
        private final int stateId = 8;
        private final short slotNum = 12;
        private final byte buttonNum = 1;
        private final ClickType clickType = ClickType.QUICK_MOVE;
    }

    @Test
    public void spigotNames() throws Exception {
        Pkt m = PacketReader.read(new PacketPlayInFlying.PacketPlayInPosition(1, 2, 3, true));
        assertEquals(Pkt.Type.MOVE, m.type);
        assertTrue(m.hasPos && m.ground);
        assertFalse(m.hasRot);
        assertEquals(3, m.z, 0);
        Pkt a = PacketReader.read(new PacketPlayInUseEntity());
        assertEquals(Pkt.Type.ATTACK, a.type);
        assertEquals(7, a.id);
        assertEquals(0.2, PacketReader.read(new PacketPlayOutExplosion()).y, 1.0E-6);
    }

    @Test
    public void mojangNames() throws Exception {
        Pkt r = PacketReader.read(new ServerboundMovePlayerPacket.Rot());
        assertTrue(r.hasRot && r.ground);
        assertFalse(r.hasPos);
        assertEquals(5, r.pitch, 0);
        Pkt a = PacketReader.read(new ServerboundInteractPacket());
        assertEquals(Pkt.Type.ATTACK, a.type);
        assertEquals(42, a.id);
        Pkt p = PacketReader.read(new ServerboundUseItemOnPacket());
        assertEquals(1, p.face);
        assertEquals(-3, p.bz);
        assertEquals(5.5, p.x, 0);
        assertTrue(p.offHand);
        Pkt c = PacketReader.read(new ServerboundContainerClickPacket());
        assertEquals(12, c.slot);
        assertEquals(1, c.button);
        assertEquals("QUICK_MOVE", c.name);
    }

    @Test
    public void outboundFormats() throws Exception {
        Pkt v = PacketReader.read(new ClientboundSetEntityMotionPacket());
        assertEquals(9, v.id);
        assertEquals(0.3, v.z, 0);
        assertEquals(2, PacketReader.read(new ClientboundExplodePacket()).y, 0);
        Pkt s = PacketReader.read(new ClientboundEntityPositionSyncPacket());
        assertEquals(77, s.id);
        assertEquals(20, s.y, 0);
        Pkt e = PacketReader.read(new ClientboundMoveEntityPacket.Pos());
        assertEquals(1, e.x, 0);
        assertEquals(-0.5, e.z, 0);
        assertNull(PacketReader.read("ilgisiz"));
    }

    // ------------------------------------------------------------------ istemciye giden, cok sik paketler

    public static class PacketPlayOutEntity {
        protected int a;
        protected short b;
        protected short c;
        protected short d;

        public static class PacketPlayOutRelEntityMove extends PacketPlayOutEntity {
            PacketPlayOutRelEntityMove(int id, int dx) {
                a = id;
                b = (short) dx;
            }
        }
    }

    public static class PacketPlayOutEntityVelocity {
        private final int a;
        private final int b = 8000;
        private final int c = 0;
        private final int d = 0;

        PacketPlayOutEntityVelocity(int id) {
            a = id;
        }
    }

    public abstract static class BundlePacket {
        private final Iterable<Object> packets;

        BundlePacket(Object... all) {
            packets = java.util.Arrays.asList(all);
        }
    }

    public static class ClientboundBundlePacket extends BundlePacket {
        ClientboundBundlePacket(Object... all) {
            super(all);
        }
    }

    @Test
    public void sentOnlyTracksPlayers() throws Exception {
        java.util.Set<Integer> players = new java.util.HashSet<>(java.util.Arrays.asList(7, 1000));
        Pkt p = PacketReader.sent(new PacketPlayOutEntity.PacketPlayOutRelEntityMove(1000, 4096), 7, players);
        assertEquals(Pkt.Type.O_ENTITY_MOVE, p.type);
        assertEquals(1000, p.id);
        assertEquals(1, p.x, 0);
        // Inek, kendisi
        assertNull(PacketReader.sent(new PacketPlayOutEntity.PacketPlayOutRelEntityMove(5000, 4096), 7, players));
        assertNull(PacketReader.sent(new PacketPlayOutEntity.PacketPlayOutRelEntityMove(7, 4096), 7, players));
        // Geri tepme yalniz kendisininki
        assertEquals(1, PacketReader.sent(new PacketPlayOutEntityVelocity(7), 7, players).x, 0);
        assertNull(PacketReader.sent(new PacketPlayOutEntityVelocity(1000), 7, players));
        // Kimlige bakilmayanlar eskisi gibi
        assertEquals(Pkt.Type.O_EXPLOSION, PacketReader.sent(new PacketPlayOutExplosion(), 7, players).type);
        assertNull(PacketReader.sent("baska", 7, players));
    }

    @Test
    public void bundles() throws Exception {
        Object a = new PacketPlayOutEntityVelocity(7);
        java.util.List<Object> in = new java.util.ArrayList<>();
        PacketReader.bundle(new ClientboundBundlePacket(a, "b")).forEach(in::add);
        assertEquals(java.util.Arrays.asList(a, "b"), in);
        assertNull(PacketReader.bundle(a));
    }
}
