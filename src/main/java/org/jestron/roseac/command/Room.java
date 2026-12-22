package org.jestron.roseac.command;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/** Hazir kontrol odasi: ortasi camla bolunmus, isikli, kapali kutu. Yalnizca tamamen bos yere kurulur. */
final class Room {

    /** Ortadan duvara; ic olcu 9 x 5 x 4. */
    private static final int HALF_LENGTH = 5;
    private static final int HALF_WIDTH = 3;
    private static final int HEIGHT = 5;

    private Room() {
    }

    /** @param at odanin ortasi, ayak hizasi. @return oyuncunun ve yetkilinin yeri; yer bos degilse null */
    static Location[] build(Location at) {
        World w = at.getWorld();
        int x = at.getBlockX(), y = at.getBlockY(), z = at.getBlockZ();
        if (w == null || y - 1 < 1 || y + HEIGHT >= w.getMaxHeight()) {
            return null;
        }
        for (int dx = -HALF_LENGTH; dx <= HALF_LENGTH; dx++) {
            for (int dz = -HALF_WIDTH; dz <= HALF_WIDTH; dz++) {
                // Taban zeminle ayni hizada olabilir; onun ustu bos olmali
                for (int dy = 0; dy < HEIGHT; dy++) {
                    if (!w.getBlockAt(x + dx, y + dy, z + dz).getType().isAir()) {
                        return null;
                    }
                }
            }
        }
        for (int dx = -HALF_LENGTH; dx <= HALF_LENGTH; dx++) {
            for (int dz = -HALF_WIDTH; dz <= HALF_WIDTH; dz++) {
                boolean wall = Math.abs(dx) == HALF_LENGTH || Math.abs(dz) == HALF_WIDTH;
                for (int dy = 0; dy < HEIGHT; dy++) {
                    Block b = w.getBlockAt(x + dx, y + dy, z + dz);
                    if (dy == 0) {
                        b.setType(wall ? Material.POLISHED_BLACKSTONE : Math.abs(dx) == 3 && dz == 0 ? Material.SEA_LANTERN : Material.SMOOTH_STONE, false);
                    } else if (dy == HEIGHT - 1) {
                        b.setType(dx % 4 == 0 && dz == 0 ? Material.SEA_LANTERN : Material.BLACK_STAINED_GLASS, false);
                    } else if (wall) {
                        b.setType(Material.BLACK_STAINED_GLASS, false);
                    } else if (dx == 0) {
                        b.setType(Material.GLASS, false);
                    }
                }
            }
        }
        return new Location[]{new Location(w, x - 2.5, y + 1, z + 0.5, -90, 0), new Location(w, x + 3.5, y + 1, z + 0.5, 90, 0)};
    }
}
