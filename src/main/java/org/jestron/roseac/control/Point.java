package org.jestron.roseac.control;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;

/** Dunyasi yuklu olmasa da saklanabilen konum. */
public final class Point {

    public final String world;
    public final double x;
    public final double y;
    public final double z;
    public final float yaw;
    public final float pitch;

    Point(String world, double x, double y, double z, float yaw, float pitch) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = yaw;
        this.pitch = pitch;
    }

    static Point of(Location l) {
        return l.getWorld() == null ? null : new Point(l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
    }

    /** @return bolum yoksa ya da eksikse null */
    static Point read(ConfigurationSection s) {
        if (s == null || !s.isSet("dunya") || !s.isSet("x") || !s.isSet("y") || !s.isSet("z")) {
            return null;
        }
        return new Point(s.getString("dunya"), s.getDouble("x"), s.getDouble("y"), s.getDouble("z"), (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    void write(ConfigurationSection s) {
        s.set("dunya", world);
        s.set("x", Math.round(x * 1000) / 1000.0);
        s.set("y", Math.round(y * 1000) / 1000.0);
        s.set("z", Math.round(z * 1000) / 1000.0);
        s.set("yaw", Math.round(yaw * 10) / 10.0);
        s.set("pitch", Math.round(pitch * 10) / 10.0);
    }

    /** @return dunyasi yuklu degilse null */
    Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z, yaw, pitch);
    }

    boolean near(Location l, double radius) {
        return l.getWorld() != null && l.getWorld().getName().equals(world) && Math.abs(l.getX() - x) <= radius && Math.abs(l.getZ() - z) <= radius
                && Math.abs(l.getY() - y) <= radius;
    }

    /** dunya x y z */
    public String text() {
        return world + " " + (int) Math.floor(x) + " " + (int) Math.floor(y) + " " + (int) Math.floor(z);
    }
}
