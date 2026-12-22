package org.jestron.roseac.compat;

import org.bukkit.Bukkit;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sunucu surumu: 1.16.5 -> 1605, 1.21.11 -> 2111, 26.1 -> 260100. */
public final class ServerVersion {

    public static final int CODE = parse(Bukkit.getBukkitVersion());

    private ServerVersion() {
    }

    public static int parse(String v) {
        Matcher m = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?").matcher(v);
        if (!m.find()) {
            return 2100;
        }
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2));
        int patch = m.group(3) == null ? 0 : Integer.parseInt(m.group(3));
        return major == 1 ? minor * 100 + patch : major * 10000 + minor * 100 + patch;
    }

    public static boolean atLeast(int code) {
        return CODE >= code;
    }

    /** Sunucu surumunun protokol numarasi (oyuncunun surumu baska yolla ogrenilemezse kullanilir). */
    public static int protocol() {
        int[][] table = {{260400, 778}, {260300, 777}, {260200, 776}, {260100, 775}, {2111, 774}, {2109, 773}, {2107, 772}, {2106, 771}, {2105, 770}, {2104, 769}, {2102, 768}, {2100, 767},
                {2005, 766}, {2003, 765}, {2002, 764}, {2000, 763}, {1904, 762}, {1903, 761}, {1901, 760}, {1900, 759}, {1802, 758},
                {1800, 757}, {1701, 756}, {1700, 755}, {1604, 754}, {1603, 753}, {1602, 751}, {1601, 736}, {1600, 735}};
        for (int[] row : table) {
            if (CODE >= row[0]) {
                return row[1];
            }
        }
        return 754;
    }
}
