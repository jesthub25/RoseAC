package org.jestron.roseac.world;

import java.util.Locale;

/** Bir blok turunun harekete etkisi. Blok adindan cikarilir; yeni surum bloklari da boylece taninir. */
public final class Traits {

    public static final int CLIMB = 1;
    public static final int SLIME = 1 << 1;
    public static final int HONEY = 1 << 2;
    public static final int BED = 1 << 3;
    public static final int STUCK = 1 << 4;
    public static final int POWDER = 1 << 5;
    public static final int SCAFFOLD = 1 << 6;
    public static final int TRAPDOOR = 1 << 7;
    public static final int LADDER = 1 << 8;
    public static final int WATER = 1 << 9;
    public static final int LAVA = 1 << 10;
    public static final int BUBBLE = 1 << 11;
    /** Sekli konuma, zamana veya oyuncuya gore degisen bloklar: kesin sayilmaz. */
    public static final int DYNAMIC = 1 << 12;
    /** Istemcinin sag tikla aninda degistirebildigi bloklar. */
    public static final int TOGGLE = 1 << 13;
    public static final int COBWEB = 1 << 14;
    /** Hareketin kuralini degistirenler: eski istemci bunlarin yerine siradan bir blok gorurse hareket kiyaslanamaz. */
    public static final int PHYSICS = CLIMB | SLIME | HONEY | STUCK | POWDER | SCAFFOLD | BUBBLE;

    public static final Traits AIR = new Traits("air");
    public static final Traits STONE = new Traits("stone");

    public final String name;
    public final int flags;
    public final double friction;
    public final double speedFactor;
    public final double jumpFactor;
    public final double stuckH;
    public final double stuckV;
    /** Blogu ilk taniyan istemcinin protokol numarasi; daha eski istemci yerine baska bir blok gorur. */
    public final int since;

    public Traits(String blockName) {
        this(blockName, 0);
    }

    public Traits(String blockName, int since) {
        this.since = since;
        String n = blockName.toLowerCase(Locale.ROOT);
        this.name = n;
        int f = 0;
        double fr = 0.6, sf = 1, jf = 1, sh = 1, sv = 1;
        switch (n) {
            case "slime_block":
                fr = 0.8;
                f |= SLIME;
                break;
            case "ice":
            case "packed_ice":
            case "frosted_ice":
                fr = 0.98;
                break;
            case "blue_ice":
                fr = 0.989;
                break;
            case "soul_sand":
                sf = 0.4;
                break;
            case "honey_block":
                sf = 0.4;
                jf = 0.5;
                f |= HONEY;
                break;
            case "ladder":
                f |= CLIMB | LADDER;
                break;
            case "vine":
            case "weeping_vines":
            case "weeping_vines_plant":
            case "twisting_vines":
            case "twisting_vines_plant":
            case "cave_vines":
            case "cave_vines_plant":
                f |= CLIMB;
                break;
            case "scaffolding":
                f |= CLIMB | SCAFFOLD | DYNAMIC;
                break;
            case "cobweb":
                f |= STUCK | COBWEB;
                sh = 0.25;
                sv = 0.05;
                break;
            case "sweet_berry_bush":
                f |= STUCK;
                sh = 0.8;
                sv = 0.75;
                break;
            case "powder_snow":
                f |= STUCK | POWDER | DYNAMIC;
                sh = 0.9;
                sv = 1.5;
                break;
            case "water":
            case "kelp":
            case "kelp_plant":
            case "seagrass":
            case "tall_seagrass":
                f |= WATER;
                break;
            case "bubble_column":
                f |= WATER | BUBBLE;
                break;
            case "lava":
                f |= LAVA;
                break;
            case "moving_piston":
            case "piston_head":
            case "piston":
            case "sticky_piston":
            case "bamboo":
            case "pointed_dripstone":
                f |= DYNAMIC;
                break;
            default:
                break;
        }
        if (n.endsWith("shulker_box")) {
            f |= DYNAMIC;
        }
        if (n.endsWith("_bed")) {
            f |= BED;
        }
        if (n.endsWith("_trapdoor")) {
            f |= TRAPDOOR | TOGGLE;
        }
        if (n.endsWith("_door") || n.endsWith("_fence_gate")) {
            f |= TOGGLE;
        }
        this.flags = f;
        this.friction = fr;
        this.speedFactor = sf;
        this.jumpFactor = jf;
        this.stuckH = sh;
        this.stuckV = sv;
    }

    public boolean is(int flag) {
        return (flags & flag) != 0;
    }
}
