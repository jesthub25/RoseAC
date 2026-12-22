package org.jestron.roseac.control;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** kontrol-alanlari.yml: kontrol odalari ve cikis yeri. Komutla degisir, elle de duzenlenebilir. */
public final class Areas {

    /** Bir kontrol alani. */
    public static final class Area {
        public final String name;
        public final Point player;
        /** Belirlenmediyse null: yetkili oyuncunun noktasina gider. */
        public final Point staff;

        Area(String name, Point player, Point staff) {
            this.name = name;
            this.player = player;
            this.staff = staff;
        }

        Point staffPlace() {
            return staff == null ? player : staff;
        }
    }

    private final File file;
    private final Map<String, Area> all = new LinkedHashMap<>();
    private Point exit;
    /** Elle bozulmus dosyanin ustune yazilmaz. */
    private boolean broken;

    Areas(File file, Logger log) {
        this.file = file;
        if (!file.exists()) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            broken = true;
            log.warning(file.getName() + " okunamadı, kontrol alanları kapalı: " + e.getMessage());
            return;
        }
        ConfigurationSection s = y.getConfigurationSection("alanlar");
        if (s != null) {
            for (String name : s.getKeys(false)) {
                all.put(name, new Area(name, Point.read(s.getConfigurationSection(name + ".oyuncu")), Point.read(s.getConfigurationSection(name + ".yetkili"))));
            }
        }
        exit = Point.read(y.getConfigurationSection("cikis"));
    }

    public synchronized Collection<Area> all() {
        return new ArrayList<>(all.values());
    }

    public synchronized Area get(String name) {
        return all.get(name);
    }

    public synchronized Point exit() {
        return exit;
    }

    /** Verilmeyen (null) nokta oldugu gibi kalir. */
    synchronized void put(String name, Point player, Point staff) {
        Area old = all.get(name);
        all.put(name, new Area(name, player == null && old != null ? old.player : player, staff == null && old != null ? old.staff : staff));
    }

    synchronized void remove(String name) {
        all.remove(name);
    }

    synchronized void exit(Point p) {
        exit = p;
    }

    /** Oyuncu noktasi belli, dunyasi yuklu ve bos olan ilk alan; yoksa null. */
    synchronized Area free(Collection<String> busy) {
        for (Area a : all.values()) {
            if (a.player != null && !busy.contains(a.name) && a.player.location() != null) {
                return a;
            }
        }
        return null;
    }

    /** En az bir alan kurulu mu. */
    public synchronized boolean ready() {
        return all.values().stream().anyMatch(a -> a.player != null);
    }

    void save() throws IOException {
        if (broken) {
            throw new IOException(file.getName() + " bozuk; düzelt ya da sil, sonra sunucuyu yeniden başlat");
        }
        YamlConfiguration y = new YamlConfiguration();
        synchronized (this) {
            for (Area a : all.values()) {
                ConfigurationSection s = y.createSection("alanlar." + a.name);
                if (a.player != null) {
                    a.player.write(s.createSection("oyuncu"));
                }
                if (a.staff != null) {
                    a.staff.write(s.createSection("yetkili"));
                }
            }
            if (exit != null) {
                exit.write(y.createSection("cikis"));
            }
        }
        Path temp = file.toPath().resolveSibling(file.getName() + ".yeni");
        Files.write(temp, y.saveToString().getBytes(StandardCharsets.UTF_8));
        Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ HubThat

    /**
     * HubThat eklentisinde ayarli yer. Dunya basina bir spawn (spawn.yml), sunucu basina bir hub (hub.yml) tutar.
     *
     * @param folder   eklentinin klasoru
     * @param world    oyuncunun geldigi dunya
     * @param hubFirst once hub'a bakilsin
     * @return ayarli degilse bos; istenen sirayla denenecek yerler
     */
    static List<Point> hubThat(File folder, String world, boolean hubFirst) {
        List<Point> out = new ArrayList<>();
        ConfigurationSection s = section(folder, "spawn.yml", "spawn");
        if (s != null) {
            add(out, s, "." + world);
        }
        ConfigurationSection h = section(folder, "hub.yml", "hub");
        if (h != null) {
            List<Point> hub = new ArrayList<>();
            add(hub, h, "");
            out.addAll(hubFirst ? 0 : out.size(), hub);
        }
        ConfigurationSection worlds = s == null ? null : s.getConfigurationSection("world");
        if (worlds != null) {
            for (String k : worlds.getKeys(true)) {
                add(out, s, "." + k);
            }
        }
        return out;
    }

    private static void add(List<Point> to, ConfigurationSection s, String end) {
        String world = s.isString("world" + end) ? s.getString("world" + end) : null;
        if (world != null && !world.trim().isEmpty() && !world.equals("__UNSET__")) {
            to.add(new Point(world, s.getDouble("x" + end), s.getDouble("y" + end), s.getDouble("z" + end), (float) s.getDouble("yaw" + end), (float) s.getDouble("pitch" + end)));
        }
    }

    private static ConfigurationSection section(File folder, String name, String key) {
        File f = new File(folder, name);
        if (!f.isFile()) {
            return null;
        }
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException e) {
            return null;
        }
        return y.getConfigurationSection(key);
    }
}
