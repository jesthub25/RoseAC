package org.jestron.roseac.physics;

import org.jestron.roseac.world.ShapeTable;

import java.io.File;
import java.io.FileReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;

/** Gelistirme araci: java ReplayMain klasor [ayrinti] */
public final class ReplayMain {

    public static void main(String[] args) throws Exception {
        ShapeTable table = ShapeTable.load(Files.newInputStream(Paths.get("src/main/resources/carpisma-1.16.txt")));
        File[] files = new File(args[0]).listFiles((d, n) -> n.endsWith(".txt"));
        Arrays.sort(files);
        long time = 0;
        int moves = 0;
        for (File f : files) {
            Replay r = Replay.read(new FileReader(f), table);
            r.verbose = args.length > 1;
            long t = System.nanoTime();
            r.run(f.getName().contains("eski"), null);
            time += System.nanoTime() - t;
            moves += r.moves;
            if (r.maxOff > 0.004 || r.spoof > 0 || r.phase > 0 || args.length > 1) {
                System.out.printf("%-34s hareket=%d enfazla=%.4f birikim=%.4f isaret=%d sahteyer=%d duvar=%d%n",
                        f.getName(), r.moves, r.maxOff, r.maxAdvantage, r.flags, r.spoof, r.phase);
            }
        }
        System.out.printf("dosya=%d hareket=%d ortalama=%.2f us%n", files.length, moves, time / 1000.0 / moves);
    }
}
