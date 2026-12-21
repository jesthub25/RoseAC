package org.jestron.roseac;

import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.UUID;

/** Oyunculari itebilecek son piston hareketleri. Sabit boyutlu halka; tarama yalnizca supheli durumda yapilir. */
public final class WorldEvents {

    private static final int SIZE = 512;
    private final UUID[] worlds = new UUID[SIZE];
    private final int[] xs = new int[SIZE];
    private final int[] ys = new int[SIZE];
    private final int[] zs = new int[SIZE];
    private final long[] times = new long[SIZE];
    private int head;

    public synchronized void piston(Block b) {
        int i = head++ & SIZE - 1;
        worlds[i] = b.getWorld().getUID();
        xs[i] = b.getX();
        ys[i] = b.getY();
        zs[i] = b.getZ();
        times[i] = System.currentTimeMillis();
    }

    public synchronized boolean pistonNear(World w, double x, double y, double z) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < SIZE; i++) {
            if (now - times[i] < 2000 && Math.abs(xs[i] - x) < 15 && Math.abs(ys[i] - y) < 15 && Math.abs(zs[i] - z) < 15 && w.getUID().equals(worlds[i])) {
                return true;
            }
        }
        return false;
    }
}
