package org.jestron.roseac.net;

/** Ag is parcacigindan ana is parcacigina tasinan, surumden bagimsiz paket ozeti. */
public final class Pkt {

    public enum Type {
        // Istemciden
        MOVE, ATTACK, INTERACT, SWING, SLOT, DIG, PLACE, USE, ACTION, ABILITIES, INPUT, TELEPORT_ACK, ACK, KEEPALIVE,
        CLICK, CLOSE, TICK_END, VEHICLE, BAD, FLOOD,
        // Istemciye
        O_VELOCITY, O_EXPLOSION, O_POSITION, O_LOOK, O_ENTITY_MOVE, O_ENTITY_POS, O_BLOCK, O_BLOCKS
    }

    public final Type type;
    /** Varis ani (System.nanoTime). */
    public long time;
    /** Bu ana kadar istemcinin onayladigi ve sunucunun gonderdigi son islem sirasi. */
    public int acked;
    public int sent;

    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public boolean ground;
    public boolean hasPos;
    public boolean hasRot;

    public int id;
    public int slot;
    public int button;
    public int bx;
    public int by;
    public int bz;
    /** Tiklanan yuz: 0 alt, 1 ust, 2 kuzey, 3 guney, 4 bati, 5 dogu. */
    public int face = -1;
    public boolean offHand;
    public boolean flag;
    public boolean[] input;
    public String name = "";
    public short[] cells;
    /** Istemciye gosterilen blok durumu ya da durumlari (oyunun kendi nesnesi). */
    public Object[] states;
    /** Yalnizca ACK icin: gecikme (ms) ve onaylanan islemin gonderildigi an. */
    public double latency;
    public long clock;
    /** Yalnizca ACK icin: istemci cevap vermiyor, onay sureden kestirildi. */
    public boolean guessed;

    public Pkt(Type type) {
        this.type = type;
    }
}
