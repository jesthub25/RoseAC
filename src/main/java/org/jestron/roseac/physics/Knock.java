package org.jestron.roseac.physics;

/** Sunucunun oyuncuya gonderdigi, istemcinin uygulayip uygulamadigi beklenen hiz. */
public final class Knock {

    public final double x;
    public final double y;
    public final double z;
    /** true: hizi degistirir (vurus), false: mevcut hiza eklenir (patlama, olta). */
    public final boolean set;
    /** Gonderilmeden hemen once ve sonra yollanan islem numaralari. */
    public final int before;
    public final int after;
    /** Uygulanmasi zorunlu mu (olta cekmesi gibi istemci tarafli olaylarda degil). */
    public final boolean required;
    public boolean possible;
    public boolean certain;
    /** Bu hizla gorulen en kucuk sapma. */
    public double best = Double.MAX_VALUE;
    /** Olculebilir bir hareket goruldu mu. */
    public boolean measured;
    /** Kesinlestikten sonra hareket gelmeden gecen onay sayisi. */
    public int silent;

    public Knock(double x, double y, double z, boolean set, int before, int after, boolean required) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.set = set;
        this.before = before;
        this.after = after;
        this.required = required;
    }

    public double horizontal() {
        return Math.sqrt(x * x + z * z);
    }
}
