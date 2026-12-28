package org.jestron.roseac.check;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Butun kontroller. Sayilar temel degerlerdir; gecerli degerler duzeyler/*.yml icindedir. Ayar dosyasindaki anahtar: Fly-A. */
public enum CheckType {

    // ad, tur, kategori, engelle, ceza, ceza-vl, bildirim-vl, dakikada azalma, aciklama
    FLY_A("Fly", "A", Category.HAREKET, true, "kick", 25, 2, 6, "Havada durma, süzülme, yükselme (fizik simülasyonu)"),
    FLY_B("Fly", "B", Category.HAREKET, true, "kick", 20, 2, 6, "Sunucu izin vermeden uçuş açma"),
    SPEED_A("Speed", "A", Category.HAREKET, true, "kick", 30, 2, 6, "Mümkün olandan hızlı yatay hareket"),
    STRAFE_A("Strafe", "A", Category.HAREKET, true, "kick", 30, 3, 6, "Havada imkânsız yön değiştirme"),
    HIGHJUMP_A("HighJump", "A", Category.HAREKET, true, "kick", 20, 2, 6, "Normalden yüksek zıplama"),
    STEP_A("Step", "A", Category.HAREKET, true, "kick", 20, 2, 6, "Zıplamadan blok çıkma"),
    SPIDER_A("Spider", "A", Category.HAREKET, true, "kick", 20, 2, 6, "Duvara tırmanma"),
    FASTCLIMB_A("FastClimb", "A", Category.HAREKET, true, "kick", 25, 2, 6, "Merdiven ve sarmaşıkta hızlı hareket"),
    JESUS_A("Jesus", "A", Category.HAREKET, true, "kick", 25, 2, 6, "Su veya lav üstünde yürüme"),
    WATERSPEED_A("WaterSpeed", "A", Category.HAREKET, true, "kick", 30, 3, 6, "Sıvı içinde hızlı hareket"),
    NOWEB_A("NoWeb", "A", Category.HAREKET, true, "kick", 25, 2, 6, "Örümcek ağında yavaşlamama"),
    NOSLOW_A("NoSlow", "A", Category.HAREKET, true, "kick", 30, 3, 6, "Yemek, yay, kalkan kullanırken yavaşlamama"),
    NOSLOW_B("NoSlow", "B", Category.HAREKET, true, "kick", 30, 3, 6, "Eğilirken yavaşlamama"),
    SPRINT_A("Sprint", "A", Category.HAREKET, true, "kick", 40, 4, 8, "Yana veya geriye koşma"),
    SPRINT_B("Sprint", "B", Category.HAREKET, true, "yok", 40, 4, 8, "Açlık yetersizken koşma"),
    NOFALL_A("NoFall", "A", Category.HAREKET, true, "kick", 20, 2, 5, "Havadayken yerde olduğunu bildirme"),
    PHASE_A("Phase", "A", Category.HAREKET, true, "kick", 20, 2, 5, "Dolu bloğun içinden geçme"),
    TIMER_A("Timer", "A", Category.HAREKET, true, "kick", 25, 3, 6, "Oyunu hızlandırma"),
    TIMER_B("Blink", "A", Category.HAREKET, true, "kick", 20, 2, 5, "Hareket paketlerini biriktirip toplu gönderme"),
    VELOCITY_A("Velocity", "A", Category.HAREKET, false, "kick", 15, 2, 3, "Geri tepmeyi almama (AntiKnockback)"),
    ELYTRA_A("ElytraFly", "A", Category.HAREKET, true, "kick", 25, 2, 6, "Elytra ile imkânsız hareket"),
    VEHICLE_A("VehicleFly", "A", Category.HAREKET, true, "kick", 20, 2, 5, "Tekne veya binekle uçma"),
    VEHICLE_B("VehicleSpeed", "A", Category.HAREKET, true, "kick", 20, 2, 5, "Tekne veya binekle aşırı hız"),

    REACH_A("Reach", "A", Category.SAVAS, true, "kick", 12, 2, 2, "Uzaktan vurma (gecikme telafili)"),
    HITBOX_A("Hitbox", "A", Category.SAVAS, true, "kick", 15, 3, 3, "Bakmadığı oyuncuya vurma"),
    KILLAURA_A("KillAura", "A", Category.SAVAS, true, "kick", 10, 2, 2, "Aynı anda birden fazla hedefe vurma"),
    KILLAURA_B("KillAura", "B", Category.SAVAS, true, "kick", 12, 2, 3, "Kol sallamadan vurma"),
    KILLAURA_C("KillAura", "C", Category.SAVAS, true, "kick", 12, 2, 3, "Duvar arkasından vurma"),
    KILLAURA_D("KillAura", "D", Category.SAVAS, true, "kick", 15, 3, 3, "Eşya kullanırken vurma"),
    KILLAURA_E("KillAura", "E", Category.SAVAS, false, "kick", 15, 3, 3, "Hareketten hemen sonra vurma (paket sırası)"),
    KILLAURA_F("KillAura", "F", Category.SAVAS, true, "kick", 12, 2, 3, "Vuruş için ani dönüp geri bakma"),
    KILLAURA_G("KillAura", "G", Category.SAVAS, true, "kick", 12, 2, 3, "Envanter tıklarken vurma"),
    KILLAURA_H("KillAura", "H", Category.SAVAS, true, "kick", 12, 2, 3, "Tek tikte dönüp hedefe kilitlenerek vurma"),
    CRITICALS_A("Criticals", "A", Category.SAVAS, true, "kick", 12, 2, 3, "Sahte kritik (küçük zıplama paketleri)"),
    AIM_A("Aim", "A", Category.SAVAS, false, "yok", 20, 3, 3, "Fare hassasiyetine uymayan bakış"),
    AIM_B("Aim", "B", Category.SAVAS, false, "kick", 10, 2, 2, "İmkânsız bakış değişimi (360 derece sarması)"),
    AIM_C("Aim", "C", Category.SAVAS, false, "yok", 15, 3, 3, "Hedefin merkezine kilitlenen bakış"),
    AIM_D("Aim", "D", Category.SAVAS, false, "yok", 10, 2, 0.5, "Hedefin yön değişimine insandan hızlı uyma (KillAura, AimAssist)"),
    ELYTRATARGET_A("ElytraTarget", "A", Category.SAVAS, true, "kick", 10, 2, 2, "Süzülürken ana elde gizli fişek (slot spam, ClickSlot)"),
    ELYTRATARGET_B("ElytraTarget", "B", Category.SAVAS, true, "kick", 10, 2, 2, "Süzülürken sol elde gizli fişek (slot spam, ClickSlot)"),
    AUTOCLICKER_A("AutoClicker", "A", Category.SAVAS, true, "yok", 30, 3, 6, "CPS sınırı"),
    AUTOCLICKER_B("AutoClicker", "B", Category.SAVAS, false, "yok", 15, 2, 2, "İnsan dışı düzenli tıklama"),

    SCAFFOLD_A("Scaffold", "A", Category.BLOK, true, "kick", 20, 3, 4, "Bakmadığı yere blok koyma"),
    SCAFFOLD_B("Scaffold", "B", Category.BLOK, true, "kick", 15, 2, 4, "Göremeyeceği yüze blok koyma"),
    SCAFFOLD_C("Scaffold", "C", Category.BLOK, true, "kick", 10, 1, 2, "Geçersiz tıklama noktası"),
    AIRPLACE_A("AirPlace", "A", Category.BLOK, true, "kick", 15, 2, 4, "Havaya veya sıvıya blok koyma"),
    BLOCKREACH_A("BlockReach", "A", Category.BLOK, true, "kick", 20, 2, 4, "Uzaktaki blokla etkileşim"),
    FASTPLACE_A("FastPlace", "A", Category.BLOK, true, "yok", 30, 4, 8, "Aşırı hızlı blok koyma"),
    FASTBREAK_A("FastBreak", "A", Category.BLOK, true, "kick", 20, 2, 4, "Bloğu süresinden önce kırma"),
    NUKER_A("Nuker", "A", Category.BLOK, true, "kick", 15, 2, 4, "Aynı anda birden fazla blok kırma"),
    NUKER_B("Nuker", "B", Category.BLOK, true, "kick", 20, 3, 4, "Bakmadığı bloğu kırma"),

    INVMOVE_A("InventoryMove", "A", Category.ENVANTER, true, "kick", 20, 3, 4, "Envanter açıkken yürüme"),
    AUTOTOTEM_A("AutoTotem", "A", Category.ENVANTER, false, "yok", 6, 1, 0.5, "Totemi insan dışı hızda yenileme"),
    STEALER_A("ChestStealer", "A", Category.ENVANTER, false, "yok", 12, 2, 2, "Sandığı sabit hızla boşaltma"),

    BADPACKETS_A("BadPackets", "A", Category.PAKET, true, "kick", 5, 1, 1, "İmkânsız paket içeriği"),
    BADPACKETS_B("BadPackets", "B", Category.PAKET, false, "kick", 12, 2, 2, "İmkânsız bakış açısı"),
    BADPACKETS_C("BadPackets", "C", Category.PAKET, false, "yok", 20, 3, 4, "Tekrarlanan yuva veya durum paketi"),
    TRANSACTION_A("Transaction", "A", Category.PAKET, false, "kick", 10, 2, 2, "Gecikme ölçüm paketlerini atlama veya engelleme"),
    PINGSPOOF_A("PingSpoof", "A", Category.PAKET, false, "yok", 20, 3, 2, "Ping değerini sahte gösterme"),
    FLOOD_A("PacketFlood", "A", Category.PAKET, true, "kick", 3, 1, 1, "Saniyede aşırı paket (çökertme denemesi)"),
    CLIENT_A("Client", "A", Category.PAKET, false, "yok", 1, 0, 0, "Yasaklı istemci markası veya kanalı"),

    ELYTRATARGET_C("ElytraTarget", "C", Category.SUPHE, false, "yok", 6, 1, 0.3, "Fişeği hep insan dışı hızda alıp bırakma"),
    TRIGGERBOT_A("TriggerBot", "A", Category.SUPHE, false, "yok", 6, 1, 0.3, "Hedef nişana girer girmez vurma alışkanlığı"),
    XRAY_A("XRay", "A", Category.SUPHE, false, "yok", 10, 1, 0.1, "Gömülü maden bulma oranı çok yüksek"),
    AUTOFISH_A("AutoFish", "A", Category.SUPHE, false, "yok", 8, 1, 0.3, "Oltayı insan dışı hızda çekme");

    /** values() her cagrida kopya uretir; sik yollarda bu kullanilir. */
    public static final CheckType[] ALL = values();
    private static final Map<String, CheckType> BY_KEY = new HashMap<>();

    static {
        for (CheckType t : ALL) {
            BY_KEY.put(t.key().toLowerCase(Locale.ROOT), t);
        }
    }

    public final String title;
    public final String letter;
    public final Category category;
    private final String key;
    private final String display;
    public final boolean block;
    public final String punishment;
    public final double punishAt;
    public final double alertAt;
    public final double decay;
    public final String description;

    CheckType(String title, String letter, Category category, boolean block, String punishment, double punishAt, double alertAt,
              double decay, String description) {
        this.title = title;
        this.letter = letter;
        this.category = category;
        this.key = title + "-" + letter;
        this.display = title + " " + letter;
        this.block = block;
        this.punishment = punishment;
        this.punishAt = punishAt;
        this.alertAt = alertAt;
        this.decay = decay;
        this.description = description;
    }

    public String key() {
        return key;
    }

    public String display() {
        return display;
    }

    public static CheckType find(String key) {
        return BY_KEY.get(key.toLowerCase(Locale.ROOT).replace(' ', '-'));
    }
}
