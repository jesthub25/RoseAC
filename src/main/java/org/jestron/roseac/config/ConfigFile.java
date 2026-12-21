package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

/** UTF-8 ayar dosyalari: yoksa jar icinden cikarilir, eksik anahtarlar jar icindekinden tamamlanir. */
final class ConfigFile {

    /** Onceki surumlerle gelen dosyalarin ozetleri (CRC32). */
    private static final Map<String, List<Long>> SHIPPED = new HashMap<>();

    static {
        SHIPPED.put("config.yml", Arrays.asList(3924764169L, 4001322284L));
        SHIPPED.put("messages.yml", Arrays.asList(1350701959L, 2892821311L));
        SHIPPED.put("yardim.yml", Collections.singletonList(3173601689L));
    }

    private static long crc(File f) throws IOException {
        CRC32 c = new CRC32();
        c.update(Files.readAllBytes(f.toPath()));
        return c.getValue();
    }

    private ConfigFile() {
    }

    static YamlConfiguration load(JavaPlugin plugin, String name) throws IOException, InvalidConfigurationException {
        File f = new File(plugin.getDataFolder(), name);
        if (f.exists() && SHIPPED.getOrDefault(name, Collections.emptyList()).contains(crc(f))) {
            // Sahibi hic degistirmemis: yeni surumun ayar ve metinleri gelsin
            Files.delete(f.toPath());
        }
        if (!f.exists()) {
            Files.createDirectories(f.getParentFile().toPath());
            try (InputStream in = plugin.getResource(name)) {
                if (in == null) {
                    throw new IOException(name + " jar icinde yok");
                }
                Files.copy(in, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (InvalidConfigurationException e) {
            throw new InvalidConfigurationException(name + ": " + e.getMessage(), e);
        }
        try (InputStream in = plugin.getResource(name)) {
            if (in != null) {
                y.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)));
            }
        }
        return y;
    }
}
