package org.jestron.roseac.physics;

/** Bir hareketin fizikle karsilastirma sonucu. */
public final class MoveResult {

    public enum Mode { NORMAL, CLIMB, STUCK, WATER, LAVA, GLIDE }

    /** Kontrol edilemedi (chunk yuklu degil vb.). */
    public boolean skipped;
    /** En yakin olasi harekete gore yatay ve dikey sapma (blok/tik). */
    public double h;
    public double v;
    /** Esya kullanirken / egilirken olmasi gereken hiza gore yatay fazlalik. */
    public double slowH;
    public Mode mode = Mode.NORMAL;
    /** Beklenen dikey hareket. */
    public double expectedY;
    public double dx;
    public double dy;
    public double dz;
    public boolean jumped;
    public boolean stepped;
    public boolean wasGround;
    /** Istemci yerde oldugunu soylediyse gercekten mumkun mu. */
    public boolean groundPossible;
    /** Hareket icin gereken tus girdisi / olasi en yuksek girdi. */
    public double input;
    /** Gereken girdinin bakis yonune gore acisi (derece). */
    public double inputAngle;
    /** Kullanilan geri tepme sayisi. */
    public int knocksUsed;
    public boolean nearDynamic;
    public boolean nearWall;
    public boolean webNear;
    public boolean waterNear;
    public boolean honeyNear;
    /** Baslangicta icinde olunmayan kesin dolu bloga girildi. */
    public boolean phased;
    /** Bloga yandan degil, ayagin altindan girildi: istemcide zemin yok (parca yuklenmedi, hayalet blok). */
    public boolean sunk;
    /** Bu tikte ayak altindaki en yakin zemine uzaklik (yoksa buyuk deger). */
    public double floor;
    /** Tik sonundaki konumun zemine uzakligi. */
    public double floorEnd;
    public double friction;

    public double total() {
        return Math.sqrt(h * h + v * v);
    }

    public double speed() {
        return Math.sqrt(dx * dx + dz * dz);
    }

    void reset() {
        skipped = false;
        h = 0;
        v = 0;
        slowH = 0;
        mode = Mode.NORMAL;
        expectedY = 0;
        dx = dy = dz = 0;
        jumped = false;
        stepped = false;
        wasGround = false;
        groundPossible = false;
        input = 0;
        inputAngle = 0;
        knocksUsed = 0;
        nearDynamic = false;
        nearWall = false;
        webNear = false;
        waterNear = false;
        honeyNear = false;
        phased = false;
        sunk = false;
        floor = 100;
        floorEnd = 100;
        friction = 0.6;
    }
}
