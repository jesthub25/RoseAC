package org.jestron.roseac.world;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.util.BoundingBox;
import org.jestron.roseac.compat.Compat;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Bukkit dunyasini fizik motorunun diline cevirir. Blok durumlari bir kez hesaplanip onbellege alinir. */
public final class BukkitWorldView implements WorldView {

    /** Tek durumlu basit bloklar icin dogrudan sonuc, digerleri icin null. */
    private static final BlockInfo[] SIMPLE = new BlockInfo[Material.values().length];
    private static final Traits[] TRAITS = new Traits[SIMPLE.length];
    private static final Map<BlockData, BlockInfo> CACHE = new ConcurrentHashMap<>();
    private static ShapeTable table;
    private static Method shapeBoxes;

    static {
        for (Material m : Material.values()) {
            if (m.name().startsWith("LEGACY_") || !m.isBlock()) {
                continue;
            }
            int i = m.ordinal();
            TRAITS[i] = new Traits(m.name());
            if (m.name().equals("AIR") || m.name().equals("CAVE_AIR") || m.name().equals("VOID_AIR")) {
                SIMPLE[i] = BlockInfo.AIR;
            }
        }
    }

    private World world;

    /** 1.16 carpisma tablosunu yukler; 1.17+ surumlerde gerekmez. */
    public static void init(InputStream shapes) throws IOException {
        if (!Compat.hasShapeApi()) {
            table = ShapeTable.load(shapes);
        } else {
            shapes.close();
        }
    }

    public void world(World w) {
        world = w;
    }

    public World world() {
        return world;
    }

    @Override
    public boolean loaded(int blockX, int blockZ) {
        return world.isChunkLoaded(blockX >> 4, blockZ >> 4);
    }

    @Override
    public BlockInfo at(int x, int y, int z) {
        return of(world.getBlockAt(x, y, z));
    }

    public static BlockInfo of(Block b) {
        Material m = b.getType();
        BlockInfo simple = SIMPLE[m.ordinal()];
        if (simple != null) {
            return simple;
        }
        BlockData data = b.getBlockData();
        BlockInfo info = CACHE.get(data);
        if (info == null) {
            info = build(b, m, data);
            CACHE.put(data, info);
        }
        return info;
    }

    private static BlockInfo build(Block b, Material m, BlockData data) {
        Traits t = TRAITS[m.ordinal()];
        if (t == null) {
            t = new Traits(m.name());
        }
        double fluid = 0;
        if (t.is(Traits.WATER | Traits.LAVA)) {
            fluid = 8 / 9.0;
            if (data instanceof Levelled) {
                int level = ((Levelled) data).getLevel();
                fluid = level == 0 || level >= 8 ? 8 / 9.0 : (8 - level) / 9.0;
            }
        } else if (data instanceof Waterlogged && ((Waterlogged) data).isWaterlogged()) {
            fluid = 8 / 9.0;
        }
        boolean open = data instanceof Openable && ((Openable) data).isOpen();
        return new BlockInfo(t, boxes(b, t, data), fluid, open);
    }

    private static Box[] boxes(Block b, Traits t, BlockData data) {
        if (t.is(Traits.WATER | Traits.LAVA)) {
            return BlockInfo.EMPTY;
        }
        if (table != null) {
            Box[] found = table.find(data.getAsString());
            if (found != null) {
                return found;
            }
            if (b.isPassable()) {
                return BlockInfo.EMPTY;
            }
            BoundingBox o = b.getBoundingBox();
            return new Box[]{new Box(o.getMinX() - b.getX(), o.getMinY() - b.getY(), o.getMinZ() - b.getZ(),
                    o.getMaxX() - b.getX(), o.getMaxY() - b.getY(), o.getMaxZ() - b.getZ())};
        }
        try {
            Object shape = Compat.collisionShape(b);
            if (shapeBoxes == null) {
                shapeBoxes = Class.forName("org.bukkit.util.VoxelShape").getMethod("getBoundingBoxes");
            }
            Collection<?> list = (Collection<?>) shapeBoxes.invoke(shape);
            if (list.isEmpty()) {
                return BlockInfo.EMPTY;
            }
            Box[] out = new Box[list.size()];
            int i = 0;
            for (Object o : list) {
                BoundingBox x = (BoundingBox) o;
                out[i++] = new Box(x.getMinX(), x.getMinY(), x.getMinZ(), x.getMaxX(), x.getMaxY(), x.getMaxZ());
            }
            if (out.length == 1 && out[0].x1 == 0 && out[0].y1 == 0 && out[0].z1 == 0 && out[0].x2 == 1 && out[0].y2 == 1 && out[0].z2 == 1) {
                return BlockInfo.CUBE;
            }
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return b.isPassable() ? BlockInfo.EMPTY : BlockInfo.CUBE;
        }
    }
}
