package org.jestron.roseac.vanish;

import org.bukkit.Material;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HandsTest {

    @Test
    public void itemsThatChangeTheWorld() {
        for (Material m : new Material[]{Material.STONE, Material.TORCH, Material.WATER_BUCKET, Material.BUCKET, Material.FLINT_AND_STEEL, Material.BONE_MEAL, Material.OAK_BOAT, Material.MINECART,
                Material.ZOMBIE_SPAWN_EGG, Material.IRON_HOE, Material.IRON_AXE, Material.IRON_SHOVEL, Material.PAINTING, Material.END_CRYSTAL}) {
            assertTrue(m.name(), Hands.builds(m));
        }
        for (Material m : new Material[]{Material.AIR, Material.BREAD, Material.MILK_BUCKET, Material.DIAMOND_SWORD, Material.IRON_PICKAXE, Material.COMPASS, Material.STICK}) {
            assertFalse(m.name(), Hands.builds(m));
        }
    }

    @Test
    public void blocks() {
        for (Material m : new Material[]{Material.CHEST, Material.BARREL, Material.RED_SHULKER_BOX, Material.CRAFTING_TABLE, Material.FURNACE, Material.HOPPER, Material.ANVIL, Material.ENDER_CHEST}) {
            assertTrue(m.name(), Hands.window(m));
        }
        for (Material m : new Material[]{Material.OAK_DOOR, Material.OAK_TRAPDOOR, Material.OAK_FENCE_GATE, Material.STONE_BUTTON, Material.LEVER}) {
            assertTrue(m.name(), Hands.passage(m) && Hands.reacts(m) && !Hands.window(m));
        }
        for (Material m : new Material[]{Material.STONE, Material.OAK_STAIRS, Material.OAK_FENCE, Material.TNT, Material.RED_BED, Material.CAKE}) {
            assertFalse(m.name(), Hands.passage(m) || Hands.window(m));
        }
        assertTrue(Hands.reacts(Material.RED_BED) && Hands.reacts(Material.CAKE) && Hands.reacts(Material.TNT));
        assertFalse(Hands.reacts(Material.STONE) || Hands.reacts(Material.OAK_STAIRS) || Hands.reacts(Material.OAK_FENCE));
    }
}
