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

/** UTF-8 ayar dosyalari: yoksa jar icinden cikarilir, eksik anahtarlar jar icindekinden tamamlanir. */
final class ConfigFile {

    private ConfigFile() {
    }

    static YamlConfiguration load(JavaPlugin plugin, String name) throws IOException, InvalidConfigurationException {
        File f = new File(plugin.getDataFolder(), name);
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
