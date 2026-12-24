package org.jestron.roseac.server;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.logging.Logger;

/** Yeniden baslatmada unutulmamasi gereken kucuk bilgiler (durum.yml): panel iletisi, bakim modu, acik raporlar. */
public final class State {

    private final File file;
    private final Logger log;
    private final YamlConfiguration yaml = new YamlConfiguration();
    private boolean dirty;
    /** Ayni anda iki yazma ayni gecici dosyayi bozmasin. */
    private final Object disk = new Object();

    public State(File file, Logger log) {
        this.file = file;
        this.log = log;
        if (file.exists()) {
            try {
                yaml.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
            } catch (IOException | InvalidConfigurationException e) {
                log.warning(file.getName() + " okunamadı, baştan oluşturulacak: " + e.getMessage());
            }
        }
    }

    public synchronized String text(String key) {
        String s = yaml.getString(key);
        return s == null ? "" : s;
    }

    public synchronized boolean flag(String key) {
        return yaml.getBoolean(key);
    }

    public synchronized List<String> list(String key) {
        return yaml.getStringList(key);
    }

    /** @param value null: silinir */
    public synchronized void set(String key, Object value) {
        yaml.set(key, value);
        dirty = true;
    }

    /** Degisiklik varsa diske yazar; arka planda cagrilir. Yazilamazsa bir sonrakinde yeniden denenir. */
    public void save() {
        synchronized (disk) {
            write();
        }
    }

    private void write() {
        String s;
        synchronized (this) {
            if (!dirty) {
                return;
            }
            dirty = false;
            s = yaml.saveToString();
        }
        try {
            Path temp = file.toPath().resolveSibling(file.getName() + ".yeni");
            Files.write(temp, s.getBytes(StandardCharsets.UTF_8));
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            synchronized (this) {
                dirty = true;
            }
            log.warning(file.getName() + " yazılamadı: " + e.getMessage());
        }
    }
}
