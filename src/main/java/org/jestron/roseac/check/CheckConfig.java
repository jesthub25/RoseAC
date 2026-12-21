package org.jestron.roseac.check;

/** Bir kontrolun ayar dosyasindan okunan hali. */
public final class CheckConfig {

    public boolean enabled = true;
    public boolean block;
    /** 0 dusuk, 1 orta, 2 yuksek. */
    public int level = 1;
    /** yok, kick veya cezalar.yml icindeki bir ceza adi. */
    public String punishment;
    public double punishAt;
    public double alertAt;
    public double decay;

    public double pick(double low, double mid, double high) {
        return level <= 0 ? low : level == 1 ? mid : high;
    }

    public int pick(int low, int mid, int high) {
        return level <= 0 ? low : level == 1 ? mid : high;
    }

    public static String levelName(int level) {
        return level <= 0 ? "dusuk" : level == 1 ? "orta" : "yuksek";
    }

    public static int levelOf(String s) {
        if (s == null) {
            return 1;
        }
        switch (s.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "dusuk":
            case "düşük":
                return 0;
            case "yuksek":
            case "yüksek":
                return 2;
            default:
                return 1;
        }
    }
}
