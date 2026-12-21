package org.jestron.roseac.world;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ShapeTest {

    @Test
    public void statesResolveToShapes() throws Exception {
        ShapeTable t = ShapeTable.load(ShapeTest.class.getResourceAsStream("/carpisma-1.16.txt"));
        assertEquals(0.5, t.find("minecraft:stone_slab[type=bottom,waterlogged=false]")[0].y2, 0);
        assertEquals(1.5, t.find("minecraft:oak_fence[east=false,north=false,south=false,waterlogged=false,west=false]")[0].y2, 0);
        assertEquals(2, t.find("minecraft:oak_stairs[facing=north,half=bottom,shape=straight,waterlogged=false]").length);
        assertEquals(0, t.find("minecraft:snow[layers=1]").length);
        assertEquals(0.875, t.find("minecraft:snow[layers=8]")[0].y2, 0);
        assertEquals(0.9375, t.find("minecraft:farmland[moisture=3]")[0].y2, 0);
        assertNull(t.find("minecraft:stone"));
    }

    @Test
    public void rayHitsBox() {
        Box b = new Box(2, 0, -1, 3, 2, 1);
        assertEquals(2, b.ray(0, 1, 0, 1, 0, 0, 8), 1.0E-9);
        assertEquals(-1, b.ray(0, 1, 0, -1, 0, 0, 8), 0);
        assertEquals(0, b.ray(2.5, 1, 0, 1, 0, 0, 8), 0);
        assertEquals(2, b.distance(0, 1, 0), 1.0E-9);
        assertTrue(b.grow(0.1, 0.1).contains(1.95, 1, 0));
    }

    @Test
    public void traits() {
        assertTrue(new Traits("OAK_TRAPDOOR").is(Traits.TRAPDOOR));
        assertTrue(new Traits("WARPED_SHULKER_BOX").is(Traits.DYNAMIC));
        assertEquals(0.989, new Traits("BLUE_ICE").friction, 0);
    }
}
