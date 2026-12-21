package org.jestron.roseac.check;

public enum Category {
    HAREKET("Hareket", "FEATHER"),
    SAVAS("Savaş", "DIAMOND_SWORD"),
    BLOK("Blok", "BRICKS"),
    ENVANTER("Envanter", "CHEST"),
    PAKET("Paket", "REPEATER"),
    SUPHE("Şüphe", "ENDER_EYE");

    public final String title;
    public final String icon;

    Category(String title, String icon) {
        this.title = title;
        this.icon = icon;
    }
}
