package org.jestron.roseac.vanish;

import org.bukkit.Material;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Sag tiklanan blok ve eldeki esya cevredekilere belli olur mu. Adla bakilir: turlerin cogu eski surumlerde yok. */
final class Hands {

    /** Yalnizca tiklayana bir pencere acanlar. */
    private static final Set<String> WINDOWS = new HashSet<>(Arrays.asList("CRAFTING_TABLE", "FURNACE", "BLAST_FURNACE", "SMOKER", "HOPPER", "DISPENSER", "DROPPER", "CRAFTER",
            "BREWING_STAND", "ENCHANTING_TABLE", "ANVIL", "CHIPPED_ANVIL", "DAMAGED_ANVIL", "GRINDSTONE", "STONECUTTER", "LOOM", "CARTOGRAPHY_TABLE", "SMITHING_TABLE", "BEACON",
            "ENDER_CHEST", "LECTERN", "COMMAND_BLOCK", "CHAIN_COMMAND_BLOCK", "REPEATING_COMMAND_BLOCK", "STRUCTURE_BLOCK", "JIGSAW"));

    private Hands() {
    }

    /** Kapagi oynayan, sesi cikan kaplar. */
    static boolean loud(Material m) {
        String n = m.name();
        return n.equals("CHEST") || n.equals("TRAPPED_CHEST") || n.equals("BARREL") || n.endsWith("SHULKER_BOX") || n.endsWith("COPPER_CHEST");
    }

    static boolean window(Material m) {
        return loud(m) || WINDOWS.contains(m.name());
    }

    /** Bos elle tiklaninca bir sey olan blok. Sunucu merdiveni ve citi de sayar, oysa onlarda bir sey olmaz. */
    static boolean reacts(Material m) {
        return m.isInteractable() && !m.name().endsWith("STAIRS") && !m.name().endsWith("_FENCE");
    }

    /** Kapi, kapak, cit kapisi, dugme, kol: bilerek kullanilabilir. */
    static boolean passage(Material m) {
        String n = m.name();
        return n.endsWith("_DOOR") || n.endsWith("TRAPDOOR") || n.endsWith("FENCE_GATE") || n.endsWith("_BUTTON") || n.equals("LEVER");
    }

    /** Bloga dokununca dunyayi degistiren esya. */
    static boolean builds(Material item) {
        String n = item.name();
        return item.isBlock() && !n.endsWith("AIR") || n.endsWith("BUCKET") && !n.equals("MILK_BUCKET") || n.endsWith("SPAWN_EGG") || n.endsWith("_HOE") || n.endsWith("_AXE") || n.endsWith("_SHOVEL") || n.endsWith("BOAT") || n.endsWith("RAFT")
                || n.endsWith("MINECART") || Arrays.asList("BONE_MEAL", "FLINT_AND_STEEL", "FIRE_CHARGE", "ARMOR_STAND", "END_CRYSTAL", "PAINTING", "ITEM_FRAME", "GLOW_ITEM_FRAME", "REDSTONE", "STRING", "LEAD",
                "FIREWORK_ROCKET", "ENDER_EYE", "SHEARS", "HONEYCOMB", "BRUSH", "GLOWSTONE_DUST", "GLASS_BOTTLE", "WRITABLE_BOOK", "WRITTEN_BOOK").contains(n);
    }
}
