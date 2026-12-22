package org.jestron.roseac.physics;

import java.util.ArrayList;
import java.util.List;

/** Bir tik icin oyuncunun olasi durumlari. Gecikme yuzunden belirsiz olan her sey iki secenekli tutulur. */
public final class MoveInput {

    /** Kosma haric yurume hizi (nitelik degeri, olasi en yuksek). */
    public double walkSpeed = 0.1;
    /** Oyuncu bu tikte kosuyor olabilir mi. */
    public boolean sprintMaybe;
    /** Kosmuyor olabilir mi. */
    public boolean walkMaybe = true;
    public final List<Double> jumps = new ArrayList<>(4);
    public double gravity = 0.08;
    public boolean slowFallMaybe;
    public boolean slowFallSure;
    /** Levitasyon seviyeleri (guc + 1); 0 = yok. Bos liste = yok. */
    public final List<Integer> levitation = new ArrayList<>(2);
    public boolean dolphin;
    public double depthStrider;
    public boolean sneakMaybe;
    public boolean sneakSure;
    public double sneakFactor = 0.3;
    public boolean useSure;
    public boolean glideMaybe;
    public boolean glideSure;
    /** Olasi havai fisek itmesi sayisi (0 = yok). */
    public int rockets;
    /** Bu tikte yapilan vurus sayisi. */
    public int attacks;
    public double stepHeight = 0.6;
    public double halfWidth = 0.3;
    public double tallHeight = 1.8;
    public double lowHeight = 1.8;
    /** Konum gondermeyen (gizli) tikler olmus olabilir mi: 1.18.1 ve alti istemcilerde 0.03 blok esigi. */
    public boolean hidden;
    /** Bu paket konum tasiyor mu. */
    public boolean position = true;
    /** Istemci 0.03 esikli mi. */
    public boolean coarse;
    /** Istemcinin protokolu: sunucudan eskiyse bazi bloklari baska gorur. */
    public int protocol = Integer.MAX_VALUE;
    /** 1.20.5+ Weaving etkisi olabilir. */
    public boolean weaving;
    public double extraH;
    public double extraV;
    /** Belirsiz bloklar: paketlenmis konumlar. */
    public final List<long[]> uncertain = new ArrayList<>(4);

    public void reset() {
        walkSpeed = 0.1;
        sprintMaybe = false;
        walkMaybe = true;
        jumps.clear();
        gravity = 0.08;
        slowFallMaybe = false;
        slowFallSure = false;
        levitation.clear();
        dolphin = false;
        depthStrider = 0;
        sneakMaybe = false;
        sneakSure = false;
        sneakFactor = 0.3;
        useSure = false;
        glideMaybe = false;
        glideSure = false;
        rockets = 0;
        attacks = 0;
        stepHeight = 0.6;
        halfWidth = 0.3;
        tallHeight = 1.8;
        lowHeight = 1.8;
        hidden = false;
        position = true;
        coarse = false;
        protocol = Integer.MAX_VALUE;
        weaving = false;
        extraH = 0;
        extraV = 0;
        uncertain.clear();
    }
}
