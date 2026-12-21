package org.jestron.roseac.world;

/** Eksenlere hizali kutu. */
public final class Box {

    public final double x1, y1, z1, x2, y2, z2;

    public Box(double x1, double y1, double z1, double x2, double y2, double z2) {
        this.x1 = x1;
        this.y1 = y1;
        this.z1 = z1;
        this.x2 = x2;
        this.y2 = y2;
        this.z2 = z2;
    }

    public static Box player(double x, double y, double z, double width, double height) {
        double h = width / 2;
        return new Box(x - h, y, z - h, x + h, y + height, z + h);
    }

    public Box grow(double h, double v) {
        return new Box(x1 - h, y1 - v, z1 - h, x2 + h, y2 + v, z2 + h);
    }

    public Box union(Box o) {
        return new Box(Math.min(x1, o.x1), Math.min(y1, o.y1), Math.min(z1, o.z1),
                Math.max(x2, o.x2), Math.max(y2, o.y2), Math.max(z2, o.z2));
    }

    public boolean overlaps(Box o) {
        return x1 < o.x2 && x2 > o.x1 && y1 < o.y2 && y2 > o.y1 && z1 < o.z2 && z2 > o.z1;
    }

    public boolean contains(double x, double y, double z) {
        return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2;
    }

    /** Noktanin kutuya en kisa uzakligi. */
    public double distance(double x, double y, double z) {
        double dx = Math.max(0, Math.max(x1 - x, x - x2));
        double dy = Math.max(0, Math.max(y1 - y, y - y2));
        double dz = Math.max(0, Math.max(z1 - z, z - z2));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Isinin kutuya giris uzakligi; isabet yoksa -1, baslangic iceride ise 0. */
    public double ray(double ox, double oy, double oz, double dx, double dy, double dz, double max) {
        double near = 0, far = max;
        for (int axis = 0; axis < 3; axis++) {
            double o = axis == 0 ? ox : axis == 1 ? oy : oz;
            double d = axis == 0 ? dx : axis == 1 ? dy : dz;
            double lo = axis == 0 ? x1 : axis == 1 ? y1 : z1;
            double hi = axis == 0 ? x2 : axis == 1 ? y2 : z2;
            if (Math.abs(d) < 1.0E-9) {
                if (o < lo || o > hi) {
                    return -1;
                }
                continue;
            }
            double a = (lo - o) / d;
            double b = (hi - o) / d;
            if (a > b) {
                double t = a;
                a = b;
                b = t;
            }
            near = Math.max(near, a);
            far = Math.min(far, b);
            if (near > far) {
                return -1;
            }
        }
        return near;
    }
}
