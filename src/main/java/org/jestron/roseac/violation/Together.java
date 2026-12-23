package org.jestron.roseac.violation;

import org.jestron.roseac.check.Category;
import org.jestron.roseac.check.CheckConfig;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.config.Checks;

import java.util.ArrayList;
import java.util.List;

/** Tek tek sinirin altinda kalan isaretler birlikte ne soyluyor. Yalnizca bir isaret geldiginde bakilir. */
final class Together {

    private static final int KINDS = 3;
    /** Sayilmak icin kendi sinirinin en az bu kadarina varmali. */
    private static final double LEAST = 0.2;
    private static final double ENOUGH = 1.2;

    private Together() {
    }

    /**
     * Farkli savas kontrolleri ayni oyuncuyu gosteriyor: hile, ayarlarini her birinin sinirinin altinda tutsa da yakalanir.
     *
     * @return ceza yazisi; yeterli degilse null
     */
    static String combat(double[] vl, Checks checks) {
        int kinds = 0;
        double sum = 0;
        StringBuilder b = new StringBuilder("birlikte:");
        for (CheckType t : CheckType.ALL) {
            CheckConfig c = checks.get(t);
            if (t.category != Category.SAVAS || !c.enabled || c.punishment.equals("yok")) {
                continue;
            }
            double share = vl[t.ordinal()] / c.punishAt;
            if (share >= LEAST) {
                kinds++;
                sum += Math.min(1, share);
                b.append(' ').append(t.display()).append(" %").append(Math.round(100 * Math.min(1, share)));
            }
        }
        return kinds >= KINDS && sum >= ENOUGH ? b.toString() : null;
    }

    /** Bildirim sinirini gecmis savas, envanter ve suphe belirtileri; azsa bos. */
    static List<String> signs(double[] vl, Checks checks) {
        List<String> out = new ArrayList<>();
        for (CheckType t : CheckType.ALL) {
            CheckConfig c = checks.get(t);
            boolean about = t.category == Category.SAVAS || t.category == Category.SUPHE || t.category == Category.ENVANTER;
            if (about && c.enabled && vl[t.ordinal()] >= Math.max(1, c.alertAt)) {
                out.add(t.display());
            }
        }
        return out.size() >= KINDS ? out : new ArrayList<>();
    }
}
