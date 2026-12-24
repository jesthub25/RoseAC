package org.jestron.roseac.vanish;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VanishOptionTest {

    private static List<String> file(String name) {
        return new BufferedReader(new InputStreamReader(VanishOptionTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)).lines().collect(Collectors.toList());
    }

    private static YamlConfiguration yaml(List<String> lines) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(String.join("\n", lines));
        return y;
    }

    private static VanishRules rules(List<String> lines) throws Exception {
        return new VanishRules(yaml(lines), Logger.getAnonymousLogger());
    }

    @Test
    public void everyOptionIsDescribed() throws Exception {
        YamlConfiguration v = yaml(file("vanish.yml")), m = yaml(file("messages.yml"));
        for (VanishOption o : VanishOption.values()) {
            assertTrue(o.key, v.isSet(o.key) && m.isString("vanishmenu.adlar." + o.key) && !m.getStringList("vanishmenu.aciklamalar." + o.key).isEmpty());
            assertNotNull(o.icon, Material.getMaterial(o.icon));
        }
    }

    /** Hepsi degisip geri donunce dosya aynen eskisi gibi olur; aciklamalar hep durur. */
    @Test
    public void togglesSurviveInFile() throws Exception {
        List<String> shipped = file("vanish.yml");
        VanishRules first = rules(shipped);
        assertFalse(first.get(VanishOption.BUILD) || first.get(VanishOption.CHAT));
        assertTrue(first.get(VanishOption.FLY));
        Map<VanishOption, Boolean> flipped = new EnumMap<>(VanishOption.class), back = new EnumMap<>(VanishOption.class);
        for (VanishOption o : VanishOption.values()) {
            flipped.put(o, !first.get(o));
            back.put(o, first.get(o));
        }
        List<String> changed = VanishRules.write(shipped, flipped, "!");
        VanishRules second = rules(changed);
        for (VanishOption o : VanishOption.values()) {
            assertEquals(o.key, flipped.get(o), second.get(o));
        }
        assertTrue(second.build && second.shoot && second.chatMark.isEmpty() && !second.fly);
        assertEquals(shipped.size(), changed.size());
        assertEquals(shipped, VanishRules.write(changed, back, "!"));
        assertEquals("\"\\#", rules(VanishRules.write(changed, back, "\"\\#")).chatMark);
    }
}
