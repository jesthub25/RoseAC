package org.jestron.roseac.world;

/** Bir blok durumunun carpisma kutulari ve sivi bilgisi. Degismez, onbellege alinir. */
public final class BlockInfo {

    public static final Box[] EMPTY = new Box[0];
    public static final Box[] CUBE = {new Box(0, 0, 0, 1, 1, 1)};
    public static final BlockInfo AIR = new BlockInfo(Traits.AIR, EMPTY, 0, false);

    public final Traits traits;
    public final Box[] boxes;
    /** Blok icindeki sivi yuksekligi: 0 yok, 8/9 kaynak. */
    public final double fluid;
    public final boolean lava;
    /** Trapdoor acik mi (merdiven ustunde tirmanilir). */
    public final boolean open;
    /** Tek parca tam kup. */
    public final boolean cube;

    public BlockInfo(Traits traits, Box[] boxes, double fluid, boolean open) {
        this.traits = traits;
        this.boxes = boxes;
        this.fluid = fluid;
        this.lava = traits.is(Traits.LAVA);
        this.open = open;
        this.cube = boxes == CUBE || boxes.length == 1 && boxes[0].x1 <= 0 && boxes[0].y1 <= 0 && boxes[0].z1 <= 0
                && boxes[0].x2 >= 1 && boxes[0].y2 >= 1 && boxes[0].z2 >= 1;
    }

    public boolean solid() {
        return boxes.length > 0;
    }

    public boolean water() {
        return fluid > 0 && !lava;
    }
}
