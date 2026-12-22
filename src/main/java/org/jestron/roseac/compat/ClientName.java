package org.jestron.roseac.compat;

/** Protokol numarasindan okunur surum adi. */
public final class ClientName {

    private static final int[] PROTOCOLS = {47, 107, 210, 315, 335, 393, 477, 573, 735, 736, 751, 753, 754, 755, 756, 757, 758, 759, 760, 761, 762,
            763, 764, 765, 766, 767, 768, 769, 770, 771, 772, 773, 774, 775, 776, 777, 778};
    private static final String[] NAMES = {"1.8", "1.9", "1.10", "1.11", "1.12", "1.13", "1.14", "1.15", "1.16", "1.16.1", "1.16.2", "1.16.3",
            "1.16.4/5", "1.17", "1.17.1", "1.18", "1.18.2", "1.19", "1.19.1/2", "1.19.3", "1.19.4", "1.20/1", "1.20.2", "1.20.3/4", "1.20.5/6",
            "1.21/1", "1.21.2/3", "1.21.4", "1.21.5", "1.21.6", "1.21.7/8", "1.21.9/10", "1.21.11", "26.1", "26.2", "26.3", "26.4"};

    private ClientName() {
    }

    public static String of(int protocol) {
        String name = "?";
        for (int i = 0; i < PROTOCOLS.length; i++) {
            if (protocol >= PROTOCOLS[i]) {
                name = NAMES[i];
            }
        }
        return protocol > PROTOCOLS[PROTOCOLS.length - 1] ? name + "+" : name;
    }
}
