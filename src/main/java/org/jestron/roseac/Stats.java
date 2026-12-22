package org.jestron.roseac;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Son 24 saatin dakikalik TPS ve oyuncu sayisi. Yeniden baslatmada kaybolmaz (istatistik.csv). */
public final class Stats {

    /** Bir dakika. */
    public static final class Sample {
        /** Dakika (epoch / 60000). */
        public final int minute;
        public final float tps;
        public final int players;

        public Sample(int minute, float tps, int players) {
            this.minute = minute;
            this.tps = tps;
            this.players = players;
        }
    }

    private static final int MAX = 1440;

    private final File file;
    private final List<Sample> samples = new ArrayList<>();
    /** Dakika icindeki en dusuk TPS ve en cok oyuncu. */
    private float low = 20;
    private int most;
    private int current;

    Stats(File file) {
        this.file = file;
        try {
            if (file.exists()) {
                for (String l : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                    String[] p = l.split(",");
                    if (p.length == 3) {
                        samples.add(new Sample(Integer.parseInt(p[0]), Float.parseFloat(p[1]), Integer.parseInt(p[2])));
                    }
                }
            }
        } catch (IOException | NumberFormatException e) {
            samples.clear();
        }
        prune(now());
    }

    private static int now() {
        return (int) (System.currentTimeMillis() / 60_000L);
    }

    /** Saniyede bir. */
    void add(double tps, int players) {
        add(now(), tps, players);
    }

    synchronized void add(int minute, double tps, int players) {
        if (current != 0 && minute != current) {
            samples.add(new Sample(current, low, most));
            low = 20;
            most = 0;
            prune(minute);
        }
        current = minute;
        low = (float) Math.min(low, tps);
        most = Math.max(most, players);
    }

    private synchronized void prune(int minute) {
        samples.removeIf(s -> s.minute <= minute - MAX || s.minute > minute);
    }

    /** Son dakikalarin kopyasi, eskiden yeniye. */
    public synchronized List<Sample> last(int minutes) {
        int from = Math.max(current, now()) - minutes;
        List<Sample> out = new ArrayList<>();
        for (Sample s : samples) {
            if (s.minute > from) {
                out.add(s);
            }
        }
        if (current != 0) {
            out.add(new Sample(current, low, most));
        }
        return out;
    }

    void save() {
        List<String> lines = new ArrayList<>();
        synchronized (this) {
            for (Sample s : samples) {
                lines.add(String.format(Locale.ROOT, "%d,%.1f,%d", s.minute, s.tps, s.players));
            }
        }
        try {
            Path temp = file.toPath().resolveSibling(file.getName() + ".yeni");
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // Yalnizca grafik; bir sonraki kayitta yeniden denenir
        }
    }
}
