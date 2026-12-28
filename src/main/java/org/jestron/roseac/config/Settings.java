package org.jestron.roseac.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** config.yml */
public final class Settings {

    /** Botun oteki komutlari. */
    private static final List<String> TAKEN = Arrays.asList("konsol", "yonet", "kontrol", "rapor", "yasak", "mute", "vanish", "vpn", "savas", "sunucu", "bagla", "itiraz", "itirazlar", "destek");

    /** Sonradan eklenen ust seviye bolumler. */
    static final List<String> TOPS = Arrays.asList("sol-el", "yetkili-sohbet");
    /** discord altindaki bolumler. */
    static final List<String> SECTIONS = Arrays.asList("ban", "mute", "bot", "konsol", "sohbet", "yetkili-sohbet", "panel", "rapor", "izleme", "itiraz");

    /** duzeyler/ icindeki kullanilan dosyanin adi. */
    public final String level;
    public final boolean onlyAlert;
    public final int joinGrace;
    public final boolean skipBedrock;
    /** Sol ele havai fisek alinamaz. */
    public final boolean offHandRocketBanned;
    public final Set<String> disabledWorlds;
    public final double minTps;
    public final int packetLimit;
    public final int transactionTimeout;

    public final boolean alertConsole;
    public final String alertSound;
    public final boolean alertsOnJoin;
    /** Belirtiler birikince hile kontrolu onerilsin. */
    public final boolean suggest;

    public final boolean fileLog;
    public final String database;
    /** Ihlal ve ceza kayitlarinin omru (ms), kaydin kendi zamanindan itibaren; 0 = silinmez. */
    public final long keepViolations;
    public final long keepPunishments;
    public final String mysqlHost;
    public final int mysqlPort;
    public final String mysqlDatabase;
    public final String mysqlUser;
    public final String mysqlPassword;

    public final boolean discord;
    /** Uyarilar ve cezalar icin webhook adresleri; bossa kapali. */
    public final String alertWebhook;
    public final String punishWebhook;
    public final String discordPing;
    /** Discord'da gorunen ad, basindaki simge ve ana komut. */
    public final String brand;
    public final String brandIcon;
    public final String brandCommand;
    public final String discordAvatar;
    public final boolean discordAlerts;
    public final boolean discordPunishments;
    public final double discordMinVl;

    /** Verilen ve kaldirilan yasaklarin haberi. */
    public final boolean banPosts;
    /** Yasaklara ozel webhook; bossa ceza yolunu izler. */
    public final String banWebhook;
    /** Yasaklara ozel kanal yazilmis mi; degilse {@link #banChannel} botun ceza kanalidir. */
    public final boolean banChannelOwn;
    public final String banChannel;
    public final String banPing;
    public final boolean banGiven;
    public final boolean banLifted;
    public final boolean banExpired;

    /** Susturma haberleri; webhook ve kanal bossa banlarin gittigi yere. */
    public final boolean mutePosts;
    public final String muteWebhook;
    public final String muteChannel;
    public final boolean muteAuto;
    public final boolean muteLifted;
    public final boolean muteExpired;

    /** Discord botu; belirtec bossa kapali. Belirtec hicbir yerde yazdirilmaz. */
    public final String botToken;
    public final String botGuild;
    public final String botAlertChannel;
    public final String botPunishChannel;
    public final Set<String> botAdmins;
    public final Set<String> botViewers;
    public final boolean botButtons;
    public final String botStatus;
    public final boolean botPower;
    /** Gunluk ozet saati: gece yarisindan beri dakika; kapaliysa -1. */
    public final int botSummary;
    public final String botHead;
    public final String botLinkRole;
    public final boolean botAvatar;

    /** Discord'dan konsol. */
    public final boolean console;
    public final Set<String> consoleRoles;
    public final List<String> consoleDenied;
    public final List<String> consoleAllowed;
    public final List<String> consoleConfirm;
    public final List<String> consoleShortcuts;
    public final String consoleChannel;
    public final boolean consoleWrite;
    public final boolean hideIp;

    /** Sohbet koprusu; kanal bossa kapali. */
    public final String chatChannel;
    public final boolean chatOut;
    public final boolean chatIn;
    public final boolean chatFaces;
    public final boolean chatJoins;
    public final boolean chatDeaths;

    /** Yetkili sohbeti; isaret bossa yalniz /ys ile yazilir. */
    public final boolean staffChat;
    public final String staffMark;
    public final boolean staffConsole;
    /** Yetkili sohbetinin Discord kanali; bossa yalniz oyunda. */
    public final String staffChannel;
    public final boolean staffIn;

    public final String panelChannel;
    public final String panelName;
    public final String panelAddress;
    public final boolean panelPlayers;
    public final boolean panelPublic;

    public final boolean reports;
    public final String reportChannel;
    public final int reportWait;
    /** Bir kisi ayni oyuncuyu bu sure icinde yeniden raporlayamaz (ms); 0 = sinir yok. */
    public final long reportRepeat;
    /** Raporlarin omru (ms); 0 = silinmez. */
    public final long keepReports;

    /** Ban itirazlari; kanal bossa banlarin gittigi kanal. */
    public final boolean appeals;
    public final String appealChannel;
    /** Oyuncularin itiraz dugmesini gordugu kanal; bossa yalniz /itiraz. */
    public final String appealRoom;
    public final String appealInvite;
    public final String appealPing;
    /** Yasaktan ve redden sonra beklenecek sureler (ms). */
    public final long appealWait;
    public final long appealAgain;
    /** Ayni yasaga en cok kac itiraz; 0 = sinirsiz. */
    public final int appealLimit;

    public final double lowTps;
    public final boolean opWatch;
    public final int joinFlood;

    public final List<String> bannedBrands;
    public final List<String> bannedChannels;

    private Settings(YamlConfiguration y, Logger log) {
        level = Checks.name(y.getString("koruma-duzeyi", "orta"));
        onlyAlert = y.getBoolean("sadece-bildirim");
        joinGrace = Math.max(10, y.getInt("giris-bekleme-tik"));
        skipBedrock = y.getBoolean("bedrock-atla");
        offHandRocketBanned = y.getBoolean("sol-el.fisek-yasak");
        disabledWorlds = new HashSet<>(y.getStringList("kapali-dunyalar"));
        minTps = y.getDouble("en-dusuk-tps");
        packetLimit = Math.max(200, y.getInt("paket-siniri"));
        transactionTimeout = y.getInt("gecikme-cevap-suresi");
        alertConsole = y.getBoolean("bildirim.konsol");
        alertSound = y.getString("bildirim.ses", "");
        alertsOnJoin = y.getBoolean("bildirim.giriste-acik");
        suggest = y.getBoolean("bildirim.kontrol-onerisi");
        fileLog = y.getBoolean("kayit.dosya");
        database = y.getString("kayit.veritabani", "sqlite").toLowerCase(Locale.ROOT);
        keepViolations = keep(y, "kayit.ihlal-suresi", 30 * 86_400_000L, log);
        keepPunishments = keep(y, "kayit.ceza-suresi", 0, log);
        mysqlHost = y.getString("kayit.mysql.adres", "localhost");
        mysqlPort = y.getInt("kayit.mysql.port", 3306);
        mysqlDatabase = y.getString("kayit.mysql.veritabani", "roseac");
        mysqlUser = y.getString("kayit.mysql.kullanici", "root");
        mysqlPassword = y.getString("kayit.mysql.sifre", "");
        String main = url(y.getString("discord.webhook", ""));
        String alerts = url(y.getString("discord.uyari-webhook", "")), punishments = url(y.getString("discord.ceza-webhook", ""));
        alertWebhook = alerts.isEmpty() ? main : alerts;
        punishWebhook = punishments.isEmpty() ? main : punishments;
        discord = y.getBoolean("discord.aktif") && !(alertWebhook.isEmpty() && punishWebhook.isEmpty());
        discordAlerts = y.getBoolean("discord.uyarilar");
        discordPunishments = y.getBoolean("discord.cezalar");
        discordPing = y.getString("discord.ceza-etiket", "").trim();
        String called = String.valueOf(y.getString("discord.isim", "")).trim();
        brand = called.isEmpty() ? "RoseAC" : called.length() > 32 ? called.substring(0, 32).trim() : called;
        brandIcon = String.valueOf(y.getString("discord.simge", "\uD83C\uDF39")).trim();
        brandCommand = command(brand);
        discordAvatar = url(y.getString("discord.resim", ""));
        discordMinVl = y.getDouble("discord.en-az-vl");
        String token = y.getString("discord.bot.token", "").trim();
        botToken = y.getBoolean("discord.bot.aktif") ? token.startsWith("Bot ") ? token.substring(4).trim() : token : "";
        botGuild = id(y, "discord.bot.sunucu-id", log);
        botAlertChannel = id(y, "discord.bot.kanal", log);
        String second = id(y, "discord.bot.ceza-kanal", log);
        botPunishChannel = second.isEmpty() ? botAlertChannel : second;
        banPosts = y.getBoolean("discord.ban.aktif");
        banWebhook = url(y.getString("discord.ban.webhook", ""));
        String own = id(y, "discord.ban.kanal", log);
        banChannelOwn = !own.isEmpty();
        banChannel = banChannelOwn ? own : botPunishChannel;
        String tag = y.getString("discord.ban.etiket", "").trim();
        // Cezalarla ayni yere dusuyorsa onlarin etiketi gecerli
        banPing = !tag.isEmpty() || banChannelOwn || !banWebhook.isEmpty() ? tag : discordPing;
        banGiven = y.getBoolean("discord.ban.banlar");
        banLifted = y.getBoolean("discord.ban.aflar");
        banExpired = y.getBoolean("discord.ban.sure-bitince");
        mutePosts = y.getBoolean("discord.mute.aktif");
        muteWebhook = url(y.getString("discord.mute.webhook", ""));
        muteChannel = id(y, "discord.mute.kanal", log);
        muteAuto = y.getBoolean("discord.mute.otomatik");
        muteLifted = y.getBoolean("discord.mute.kaldirilanlar");
        muteExpired = y.getBoolean("discord.mute.sure-bitince");
        if (y.getBoolean("discord.bot.aktif") && token.isEmpty()) {
            log.warning("config.yml: discord.bot.aktif açık ama token boş, bot çalışmayacak.");
        }
        botAdmins = ids(y, "discord.bot.yetkili-roller", log);
        botViewers = ids(y, "discord.bot.izleyici-roller", log);
        botButtons = y.getBoolean("discord.bot.dugmeler");
        botStatus = String.valueOf(y.getString("discord.bot.durum-yazisi"));
        botPower = y.getBoolean("discord.bot.acilis-kapanis");
        botSummary = clock(String.valueOf(y.getString("discord.bot.gunluk-ozet")), log);
        botHead = url(String.valueOf(y.getString("discord.bot.kafa-resmi")));
        botLinkRole = id(y, "discord.bot.eslesen-rol", log);
        botAvatar = y.getBoolean("discord.bot.gul-resmi");
        console = y.getBoolean("discord.konsol.aktif");
        consoleRoles = ids(y, "discord.konsol.roller", log);
        consoleDenied = y.getStringList("discord.konsol.yasakli");
        consoleAllowed = y.getStringList("discord.konsol.izinli");
        consoleConfirm = y.getStringList("discord.konsol.onay");
        List<String> quick = y.getStringList("discord.konsol.kisayollar");
        consoleShortcuts = quick.size() > 20 ? quick.subList(0, 20) : quick;
        consoleChannel = console ? id(y, "discord.konsol.kanal", log) : "";
        consoleWrite = y.getBoolean("discord.konsol.kanaldan-komut") && !consoleChannel.isEmpty();
        hideIp = y.getBoolean("discord.konsol.ip-gizle");
        chatChannel = id(y, "discord.sohbet.kanal", log);
        chatOut = y.getBoolean("discord.sohbet.oyundan-discorda") && !chatChannel.isEmpty();
        chatIn = y.getBoolean("discord.sohbet.discorddan-oyuna") && !chatChannel.isEmpty();
        chatFaces = y.getBoolean("discord.sohbet.oyuncu-gorunumu");
        chatJoins = y.getBoolean("discord.sohbet.giris-cikis");
        chatDeaths = y.getBoolean("discord.sohbet.olum");
        panelChannel = id(y, "discord.panel.kanal", log);
        staffChat = y.getBoolean("yetkili-sohbet.aktif");
        String mark = y.getString("yetkili-sohbet.isaret");
        staffMark = mark == null ? "" : mark.trim();
        staffConsole = y.getBoolean("yetkili-sohbet.konsol");
        String room = staffChat ? id(y, "discord.yetkili-sohbet.kanal", log) : "";
        if (!room.isEmpty() && Arrays.asList(chatChannel, consoleChannel, panelChannel).contains(room)) {
            log.warning("config.yml: discord.yetkili-sohbet.kanal başka bir işte de kullanılıyor (sohbet, konsol ya da panel). Yetkililerin yazdıkları oraya düşmesin diye kapatıldı, ayrı bir kanal yaz.");
            room = "";
        }
        staffChannel = room;
        staffIn = y.getBoolean("discord.yetkili-sohbet.discorddan-oyuna") && !staffChannel.isEmpty();
        String shown = String.valueOf(y.getString("discord.panel.ad")).trim();
        panelName = shown.isEmpty() || shown.equals("null") ? "Sunucu" : shown;
        String address = y.getString("discord.panel.adres");
        panelAddress = address == null ? "" : address.trim();
        panelPlayers = y.getBoolean("discord.panel.oyuncu-listesi");
        panelPublic = y.getBoolean("discord.panel.herkese-acik");
        reports = y.getBoolean("discord.rapor.aktif");
        String third = id(y, "discord.rapor.kanal", log);
        reportChannel = third.isEmpty() ? botAlertChannel : third;
        reportWait = Math.max(0, y.getInt("discord.rapor.bekleme"));
        reportRepeat = keep(y, "discord.rapor.ayni-oyuncu", 6 * 3_600_000L, log);
        keepReports = keep(y, "discord.rapor.saklama", 0, log);
        appeals = y.getBoolean("discord.itiraz.aktif");
        String desk = id(y, "discord.itiraz.yetkili-kanal", log);
        appealChannel = desk.isEmpty() ? banChannel : desk;
        String open = id(y, "discord.itiraz.oyuncu-kanal", log);
        if (!open.isEmpty() && open.equals(appealChannel)) {
            log.warning("config.yml: discord.itiraz.oyuncu-kanal ile yetkili-kanal aynı olamaz; itirazları oyuncular da görürdü. Düğme iletisi kapatıldı, ayrı bir kanal yaz.");
            open = "";
        }
        appealRoom = open;
        appealInvite = String.valueOf(y.getString("discord.itiraz.davet", "")).trim();
        appealPing = String.valueOf(y.getString("discord.itiraz.etiket", "")).trim();
        appealWait = keep(y, "discord.itiraz.bekleme", 0, log);
        appealAgain = keep(y, "discord.itiraz.yeniden", 7 * 86_400_000L, log);
        appealLimit = Math.max(0, y.getInt("discord.itiraz.en-cok"));
        lowTps = y.getDouble("discord.izleme.dusuk-tps");
        opWatch = y.getBoolean("discord.izleme.op-bekcisi");
        joinFlood = y.getInt("discord.izleme.giris-saldirisi");
        bannedBrands = lower(y.getStringList("istemci.yasakli-markalar"));
        bannedChannels = lower(y.getStringList("istemci.yasakli-kanallar"));
    }

    private static String id(YamlConfiguration y, String key, Logger log) {
        return id(String.valueOf(y.getString(key)), key, log);
    }

    /** Liste, tek deger ya da virgullu yazim. */
    static Set<String> ids(YamlConfiguration y, String key, Logger log) {
        Set<String> out = new HashSet<>();
        for (String s : y.isList(key) ? y.getStringList(key) : Arrays.asList(String.valueOf(y.getString(key)).split("[,\\s]+"))) {
            String id = id(s, key, log);
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    /** Discord kimligi: yalniz rakam; etiket olarak yapistirilani (<#..>, <@&..>) da anlar. */
    private static String id(String raw, String key, Logger log) {
        String s = raw.trim().replaceAll("^<[#@&!]*(\\d+)>$", "$1");
        if (s.isEmpty() || s.equals("null") || s.equals("0")) {
            return "";
        }
        if (!s.matches("\\d{15,21}")) {
            log.warning("config.yml: " + key + " bir Discord ID'si değil: \"" + s + "\" (kanala ya da role sağ tıkla > ID'yi kopyala)");
            return "";
        }
        return s;
    }

    /** "21:00" -> 1260; bos ya da bozuksa -1. */
    static int clock(String s, Logger log) {
        s = s.trim();
        // Tirnaksiz yazilan 21:00, YAML 1.1'de altmislik sayi olarak 1260 okunur
        if (s.matches("\\d{1,4}") && Integer.parseInt(s) < 1440) {
            int n = Integer.parseInt(s);
            return n < 24 ? n * 60 : n;
        }
        if (s.matches("([01]?\\d|2[0-3])[:.][0-5]\\d")) {
            String[] p = s.split("[:.]");
            return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
        }
        if (!s.isEmpty() && !s.equals("null")) {
            log.warning("config.yml: discord.bot.gunluk-ozet anlaşılamadı: \"" + s + "\" (örnek: \"21:00\")");
        }
        return -1;
    }

    /** Botun /roseac komutunun Discord'daki adi: "Loca" ise /loca. Ad uygun degilse ya da botun baska komutuyla ayniysa roseac kalir. */
    public static String command(String name) {
        String c = Normalizer.normalize(name.replace('ı', 'i'), Normalizer.Form.NFD).toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9_-]", "");
        return c.isEmpty() || c.length() > 32 || TAKEN.contains(c) ? "roseac" : c;
    }

    private static String url(String s) {
        return s.trim().startsWith("http") ? s.trim() : "";
    }

    private static List<String> lower(List<String> in) {
        List<String> out = new ArrayList<>();
        for (String s : in) {
            if (!s.trim().isEmpty()) {
                out.add(s.trim().toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }

    public static Settings load(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        YamlConfiguration y = ConfigFile.load(plugin, "config.yml");
        String moved = Checks.migrate(plugin.getDataFolder(), y);
        if (moved != null) {
            saveLevel(plugin, moved);
            y.set("koruma-duzeyi", moved);
            plugin.getLogger().info("Eski kontroller.yml ayarların duzeyler/" + moved + ".yml olarak taşındı ve kullanılıyor.");
        }
        carryOver(plugin, y);
        addSections(plugin);
        return new Settings(y, plugin.getLogger());
    }

    /** Yalniz sayi gun sayilir; anlasilmayan deger kayitlari silmesin ya da sonsuza dek tutmasin diye varsayilana doner. */
    static long keep(YamlConfiguration y, String key, long fallback, Logger log) {
        String s = y.getString(key);
        s = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        if (s.equals("0") || s.equals("kapali") || s.equals("sinirsiz") || s.equals("suresiz")) {
            return 0;
        }
        long ms = Punishments.duration(s.matches("\\d+") ? s + "d" : s);
        if (ms > 0) {
            return ms;
        }
        log.warning("config.yml: " + key + " anlaşılamadı: \"" + s + "\". Örnek: 3d, 12h, 30m, 1w ya da 0 (silinmez). Şimdilik "
                + (fallback > 0 ? Punishments.format(fallback) : "silinmez") + " kullanılıyor.");
        return fallback;
    }

    /** 1.1.0'dan gecis: "saklama-gun: 30" satiri "ihlal-suresi: 30d" olur. */
    private static void carryOver(JavaPlugin plugin, YamlConfiguration y) throws IOException {
        if (!y.isSet("kayit.saklama-gun") || y.isSet("kayit.ihlal-suresi")) {
            return;
        }
        int days = Math.max(0, y.getInt("kayit.saklama-gun"));
        String value = days == 0 ? "0" : days + "d";
        Path f = new File(plugin.getDataFolder(), "config.yml").toPath();
        Files.write(f, YamlEditor.renameRetention(Files.readAllLines(f, StandardCharsets.UTF_8), value), StandardCharsets.UTF_8);
        y.set("kayit.ihlal-suresi", value);
        plugin.getLogger().info("config.yml: kayit.saklama-gun artık kayit.ihlal-suresi (" + value + ").");
    }

    /** Botun yazacagi butun kanallar. */
    public Set<String> botChannels() {
        Set<String> out = new LinkedHashSet<>(Arrays.asList(botAlertChannel, botPunishChannel, banPosts ? banChannel : "", mutePosts ? muteChannel : "", reports ? reportChannel : "", consoleChannel, chatChannel, staffChannel, panelChannel,
                appeals ? appealChannel : "", appeals ? appealRoom : ""));
        out.remove("");
        return out;
    }

    /** Mesaj icerigini okumak gerekiyor mu (Discord'da ayrica acilmasi gereken izin). */
    public boolean readsMessages() {
        return chatIn || staffIn || consoleWrite;
    }

    /** Eski surumden gecis: yeni bolumler dosyada yoksa aciklamalariyla eklenir; var olan satirlara dokunulmaz. */
    private static void addSections(JavaPlugin plugin) throws IOException, InvalidConfigurationException {
        Path f = new File(plugin.getDataFolder(), "config.yml").toPath();
        List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
        YamlConfiguration own = new YamlConfiguration();
        own.loadFromString(String.join("\n", lines));
        List<String> missing = new ArrayList<>();
        for (String s : SECTIONS) {
            if (!own.isConfigurationSection("discord." + s)) {
                missing.add(s);
            }
        }
        if (!own.isConfigurationSection("discord")) {
            missing.clear();
        }
        List<String> tops = new ArrayList<>(TOPS);
        tops.removeIf(own::isSet);
        if (missing.isEmpty() && tops.isEmpty()) {
            return;
        }
        List<String> jar;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(plugin.getResource("config.yml"), StandardCharsets.UTF_8))) {
            jar = r.lines().collect(Collectors.toList());
        }
        List<String> next = lines;
        for (String s : missing) {
            next = YamlEditor.addSection(next, "discord", YamlEditor.section(jar, s));
        }
        for (String s : tops) {
            next = YamlEditor.append(next, YamlEditor.top(jar, s));
        }
        missing.addAll(0, tops);
        new YamlConfiguration().loadFromString(String.join("\n", next));
        Files.write(f, next, StandardCharsets.UTF_8);
        plugin.getLogger().info("config.yml: yeni ayarlar eklendi: " + String.join(", ", new LinkedHashSet<>(missing)));
    }

    /** Secilen koruma duzeyini config.yml dosyasina yazar; yorumlar korunur. */
    public static void saveLevel(JavaPlugin plugin, String level) throws IOException {
        Path f = new File(plugin.getDataFolder(), "config.yml").toPath();
        Files.write(f, YamlEditor.setTop(Files.readAllLines(f, StandardCharsets.UTF_8), "koruma-duzeyi", level), StandardCharsets.UTF_8);
    }
}
