package org.jestron.roseac.vanish;

/** Menuden acilip kapanan vanish.yml ayarlari. true: serbest ya da acik. */
public enum VanishOption {

    BUILD("blok", true, "GRASS_BLOCK"),
    TOUCH("etkilesim", true, "OAK_DOOR"),
    SHOOT("firlat", true, "BOW"),
    HIT("oyuncuya-vur", true, "IRON_SWORD"),
    HIT_MOBS("canliya-vur", true, "ZOMBIE_HEAD"),
    PICKUP("esya-al", true, "HOPPER"),
    DROP("esya-at", true, "DROPPER"),
    DAMAGE("hasar-al", true, "TOTEM_OF_UNDYING"),
    /** Dosyada isaret durur: bossa sohbet serbest. */
    CHAT("sohbet-isareti", true, "WRITABLE_BOOK"),
    FLY("ucus", false, "ELYTRA"),
    QUIET_CHESTS("sessiz-sandik", false, "CHEST"),
    FAKE_MESSAGES("sahte-giris-cikis", false, "OAK_SIGN"),
    ON_JOIN("giriste-gizli", false, "ENDER_EYE"),
    TELL_STAFF("yetkililere-bildir", false, "BELL");

    public final String key;
    /** Yasaklanan bir is mi; degilse acilip kapanan bir ozellik. */
    public final boolean ban;
    public final String icon;

    VanishOption(String key, boolean ban, String icon) {
        this.key = key;
        this.ban = ban;
        this.icon = icon;
    }
}
