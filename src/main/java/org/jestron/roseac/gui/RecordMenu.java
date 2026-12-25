package org.jestron.roseac.gui;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Punishments.Punishment;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Ban;
import org.jestron.roseac.violation.Bans;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.Staff;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Oyuncu dosyasi: sicil, ihlal gecmisi, yasaklar ve susturmalar sekmelerde. Cevrimdisi oyuncu da olur. */
public final class RecordMenu extends Menu {

    public enum Tab {
        SICIL("roseac.izle"), IHLAL("roseac.izle"), BAN("roseac.ban"), MUTE("roseac.mute");

        final String permission;

        Tab(String permission) {
            this.permission = permission;
        }
    }

    /** Sicildeki kayitlarin sinifi: simge, renkli ad ve suzgec bununla. */
    enum Sort {
        BAN("ban", Material.IRON_BARS), MUTE("mute", Material.FEATHER), UYARI("uyari", Material.BLAZE_POWDER), ATMA("atma", Material.LEATHER_BOOTS),
        KONTROL("kontrol", Material.SPAWNER), SAVAS("savas", Material.IRON_SWORD), NOT("not", Material.WRITABLE_BOOK), AF("af", Material.LIME_DYE), DIGER("diger", Material.PAPER);

        final String key;
        final Material icon;

        Sort(String key, Material icon) {
            this.key = key;
            this.icon = icon;
        }
    }

    private static final int SIZE = 28;
    private static final int WIDTH = 42;
    private static final int MARKS = 500;
    private static final Map<String, CheckType> CHECKS = Arrays.stream(CheckType.ALL).collect(Collectors.toMap(t -> t.display().toLowerCase(Locale.ROOT), t -> t, (a, b) -> a));

    private final String name;
    private final ItemStack skull;
    private final List<Log.Mark> marks;
    private Log.Page page;
    /** Hile basina toplamlar; istenmediyse null. */
    private List<Log.Group> groups;
    private List<Ban> bans;
    private List<Ban> mutes;
    private Tab tab;
    /** Sicil suzgeci; hepsi icin null. */
    private Sort sort;
    /** Ihlal suzgeci: kontrolun adi; hepsi icin null. */
    private String check;
    private boolean grouped;
    private int at;
    private boolean busy;

    private RecordMenu(RoseAC plugin, String name, ItemStack skull, List<Log.Mark> marks, Log.Page page, Tab tab) {
        super(plugin, 54, plugin.messages().text("dosya.baslik", "oyuncu", name));
        this.name = name;
        this.skull = skull;
        this.marks = marks;
        this.page = page;
        this.tab = tab;
    }

    /** Veritabani arka planda okunur, menu hazir olunca acilir. */
    public static void show(RoseAC plugin, Player viewer, String wanted, Tab tab) {
        if (!viewer.hasPermission(tab.permission)) {
            plugin.messages().send(viewer, "komut.izin-yok");
            return;
        }
        if ((tab == Tab.SICIL || tab == Tab.IHLAL) && !plugin.log().database()) {
            plugin.messages().send(viewer, "komut.kayit-kapali");
            return;
        }
        Player online = Bukkit.getPlayerExact(wanted);
        String asked = online == null ? wanted : online.getName(), id = online == null ? null : online.getUniqueId().toString();
        plugin.log().marks(asked, MARKS, marks -> plugin.log().history(asked, null, 1, SIZE, page -> {
            String name = online != null ? asked : !marks.isEmpty() ? marks.get(0).player : !page.rows.isEmpty() ? page.rows.get(0).player : asked;
            String uuid = id != null ? id : !page.rows.isEmpty() ? page.rows.get(0).uuid : marks.stream().map(m -> m.uuid).filter(u -> u != null && u.length() == 36).findFirst().orElse(null);
            ItemStack skull = MutesMenu.skull(uuid, plugin.messages().text("dosya.ad", "oyuncu", name), null);
            Sched.player(plugin, viewer, () -> {
                if (viewer.isOnline()) {
                    RecordMenu m = new RecordMenu(plugin, name, skull, marks, page, tab);
                    m.open(viewer);
                    m.fetch(viewer);
                }
            });
        }));
    }

    @Override
    boolean allowed(Player p) {
        return p.hasPermission(tab.permission);
    }

    // ------------------------------------------------------------------ okuma

    /** Sekmenin eksik verisini okur; gelene kadar ekranda "yukleniyor" durur. */
    private void fetch(Player viewer) {
        if (tab == Tab.BAN && bans == null) {
            load(viewer, plugin.bans()::history, all -> bans = all);
        } else if (tab == Tab.MUTE && mutes == null) {
            load(viewer, plugin.mutes()::history, all -> mutes = all);
        } else if (tab == Tab.IHLAL && grouped && groups == null) {
            pause(viewer);
            plugin.log().groups(name, all -> done(viewer, () -> groups = all));
        }
    }

    private interface History {
        void read(String name, Consumer<List<Ban>> result);
    }

    private void load(Player viewer, History from, Consumer<List<Ban>> to) {
        pause(viewer);
        from.read(name, all -> done(viewer, () -> to.accept(all == null ? Collections.emptyList() : all)));
    }

    private void pause(Player viewer) {
        busy = true;
        redraw(viewer);
    }

    private void done(Player viewer, Runnable set) {
        Sched.player(plugin, viewer, () -> {
            set.run();
            busy = false;
            if (viewer.isOnline() && getInventory().getViewers().contains(viewer)) {
                redraw(viewer);
            }
        });
    }

    /** Ihlaller sayfa sayfa okunur: binlerce olabilir. */
    private void turn(Player viewer, int wanted) {
        String only = check;
        pause(viewer);
        plugin.log().history(name, only, wanted, SIZE, p -> done(viewer, () -> page = p));
    }

    private void go(Player viewer, Tab to) {
        if (busy) {
            return;
        }
        tab = to;
        at = 0;
        sort = null;
        grouped = false;
        Compat.sound(viewer, "item.book.page_turn", 0.7f, 1.1f);
        if (check != null) {
            check = null;
            turn(viewer, 1);
            return;
        }
        redraw(viewer);
        fetch(viewer);
    }

    // ------------------------------------------------------------------ cizim

    @Override
    void draw(Player viewer) {
        frame(6);
        header();
        tab(viewer, 1, Tab.SICIL, Material.WRITTEN_BOOK, "dosya.sekme-sicil", marks.size());
        tab(viewer, 2, Tab.IHLAL, Material.REDSTONE_TORCH, "dosya.sekme-ihlal", check == null ? page.total : -1);
        tab(viewer, 6, Tab.BAN, Material.IRON_BARS, "dosya.sekme-ban", bans == null ? -1 : bans.size());
        tab(viewer, 7, Tab.MUTE, Material.FEATHER, "dosya.sekme-mute", mutes == null ? -1 : mutes.size());
        set(49, item(Material.BARRIER, text("menu.kapat"), null), k -> viewer.closeInventory());
        PlayerData d = data();
        if (d != null && viewer.hasPermission("roseac.izle")) {
            set(45, item(Material.PLAYER_HEAD, text("dosya.profil"), lines("dosya.profil-aciklama")), k -> ProfileMenu.show(plugin, viewer, d));
        }
        if (viewer.hasPermission("roseac.ceza")) {
            set(53, glow(item(Material.ANVIL, text("menu.ceza-ad"), lines("menu.ceza"))), k -> PenaltyMenu.show(plugin, viewer, name));
        }
        if (busy) {
            set(22, item(Material.CLOCK, text("dosya.yukleniyor"), null), null);
            return;
        }
        switch (tab) {
            case SICIL:
                records(viewer);
                break;
            case IHLAL:
                if (grouped) {
                    byCheck(viewer);
                } else {
                    violations(viewer);
                }
                break;
            default:
                penalties(viewer, tab == Tab.BAN ? bans : mutes);
        }
    }

    private PlayerData data() {
        Player p = Bukkit.getPlayerExact(name);
        return p == null ? null : plugin.data(p);
    }

    private void header() {
        int[] n = new int[Sort.values().length];
        for (Log.Mark m : marks) {
            n[sort(plugin, m.kind).ordinal()]++;
        }
        ItemStack top = skull.clone();
        ItemMeta meta = top.getItemMeta();
        if (meta != null) {
            List<String> lore = new ArrayList<>(lines("dosya.ozet", "durum", text(Bukkit.getPlayerExact(name) == null ? "rapormenu.cevrimdisi" : "rapormenu.cevrimici"), "ban", n[Sort.BAN.ordinal()], "mute", n[Sort.MUTE.ordinal()],
                    "uyari", n[Sort.UYARI.ordinal()], "atma", n[Sort.ATMA.ordinal()], "kontrol", n[Sort.KONTROL.ordinal()], "not", n[Sort.NOT.ordinal()]));
            Ban banned = plugin.bans().of(name), muted = plugin.mutes().of(name);
            if (banned != null) {
                lore.add(text("dosya.simdi-yasakli", "sebep", banned.reason));
            }
            if (muted != null) {
                lore.add(text("dosya.simdi-susturulmus", "sebep", muted.reason));
            }
            meta.setLore(lore);
            top.setItemMeta(meta);
        }
        set(4, top, null);
    }

    /** @param count bilinmiyorsa -1 */
    private void tab(Player viewer, int slot, Tab t, Material icon, String key, int count) {
        if (!viewer.hasPermission(t.permission) || (t == Tab.SICIL || t == Tab.IHLAL) && !plugin.log().database()) {
            return;
        }
        List<String> lore = new ArrayList<>();
        if (count >= 0) {
            lore.add(text("dosya.sekme-adet", "adet", count));
        }
        lore.add(text(t == tab ? "dosya.sekme-acik" : "dosya.sekme-tikla"));
        ItemStack i = plain(item(icon, text(key), lore));
        set(slot, t == tab ? glow(i) : i, t == tab ? null : k -> go(viewer, t));
    }

    /** Kendi aciklamasi olan esyalarin (canavar dogurucu, imzali kitap) eklentileri gorunmesin. */
    static ItemStack plain(ItemStack i) {
        ItemMeta m = i.getItemMeta();
        if (m != null) {
            m.addItemFlags(ItemFlag.values());
            i.setItemMeta(m);
        }
        return i;
    }

    private static int slot(int i) {
        return 10 + i / 7 * 9 + i % 7;
    }

    private void empty(String key) {
        set(22, item(Material.LIME_DYE, text(key), null), null);
    }

    private void arrows(int now, int pages, Consumer<Integer> to) {
        if (now > 0) {
            set(48, item(Material.ARROW, text("menu.onceki"), lines("dosya.sayfa", "sayfa", now, "sayfalar", pages)), k -> to.accept(now - 1));
        }
        if (now < pages - 1) {
            set(50, item(Material.ARROW, text("menu.sonraki"), lines("dosya.sayfa", "sayfa", now + 2, "sayfalar", pages)), k -> to.accept(now + 1));
        }
    }

    private void flip(Player viewer, int to) {
        at = to;
        Compat.sound(viewer, "item.book.page_turn", 0.7f, 1f);
        redraw(viewer);
    }

    // ------------------------------------------------------------------ sicil

    /** Cezalar.yml'deki adlar da taninir: sahibinin ekledigi ceza turune gore siniflanir. */
    static Sort sort(RoseAC plugin, String kind) {
        switch (kind) {
            case "yetkili-ban":
            case "ip-ban":
                return Sort.BAN;
            case "mute":
            case "oto-mute":
                return Sort.MUTE;
            case "uyari":
                return Sort.UYARI;
            case "yetkili-kick":
            case "kick":
                return Sort.ATMA;
            case "kontrol":
                return Sort.KONTROL;
            case "savas":
                return Sort.SAVAS;
            case "not":
                return Sort.NOT;
            case "af":
            case "unmute":
                return Sort.AF;
            default:
                Punishment p = plugin.punishments().get(kind);
                return p != null ? p.kind == Punishments.Kind.BAN ? Sort.BAN : p.kind == Punishments.Kind.KICK ? Sort.ATMA : Sort.DIGER : kind.contains("ban") ? Sort.BAN : Sort.DIGER;
        }
    }

    /** Tek islemin simgesi; yetkili karnesinde de kullanilir. @param who satirda gorunecek kisi */
    static ItemStack icon(RoseAC plugin, String kind, String reason, String detail, long time, String who, boolean deed) {
        Sort s = sort(plugin, kind);
        boolean staff = Arrays.asList("yetkili-ban", "ip-ban", "mute", "yetkili-kick", "uyari", "kontrol", "not", "af", "unmute", "rapor").contains(kind);
        List<String> lore = new ArrayList<>();
        String key = kind.equals("oto-mute") ? "oto-mute" : kind.equals("ip-ban") ? "ip-ban" : kind.equals("unmute") ? "unmute" : kind.equals("rapor") ? "rapor" : s.key;
        for (String l : wrapped(reason)) {
            lore.add(plugin.messages().text(lore.isEmpty() ? "dosya.sebep" : "dosya.devam", "metin", l));
        }
        if (detail != null && !detail.isEmpty()) {
            boolean first = true;
            for (String l : wrapped(detail)) {
                lore.add(plugin.messages().text(!first ? "dosya.devam" : kind.equals("oto-mute") ? "dosya.yazdigi" : staff && (s == Sort.BAN || s == Sort.MUTE) ? "dosya.sure" : "dosya.ayrinti", "metin", l));
                first = false;
            }
        }
        lore.add(plugin.messages().text(deed ? "dosya.oyuncu" : kind.equals("savas") ? "dosya.rakip" : staff || kind.equals("oto-mute") ? "dosya.yetkili" : "dosya.koruma", "ad", "CONSOLE".equals(who) ? "Konsol" : who));
        lore.add(plugin.messages().text("dosya.tarih", "tarih", Bans.date(time), "once", ago(plugin, time)));
        return plain(item(kind.equals("rapor") ? Material.PAPER : s.icon, plugin.messages().text("sicil.turler." + key), lore));
    }

    static List<String> wrapped(String text) {
        List<String> all = ReportMenu.wrap(ChatColor.stripColor(String.valueOf(text)).trim(), WIDTH);
        return all.size() > 5 ? all.subList(0, 5) : all;
    }

    static String ago(RoseAC plugin, long time) {
        long ms = System.currentTimeMillis() - time;
        return ms < 60_000L ? plugin.messages().text("dosya.az-once") : plugin.messages().text("dosya.once", "sure", Punishments.format(ms));
    }

    private void records(Player viewer) {
        List<Log.Mark> all = sort == null ? marks : marks.stream().filter(m -> sort(plugin, m.kind) == sort).collect(Collectors.toList());
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE), now = Math.min(at, pages - 1);
        for (int i = now * SIZE, n = 0; i < all.size() && n < SIZE; i++, n++) {
            Log.Mark m = all.get(i);
            set(slot(n), icon(plugin, m.kind, m.reason, m.detail, m.time, m.by, false), null);
        }
        if (all.isEmpty()) {
            empty(sort == null ? "dosya.sicil-bos" : "dosya.suzgec-bos");
        }
        if (!marks.isEmpty()) {
            set(47, item(Material.HOPPER, text("dosya.suzgec", "secim", sort == null ? text("dosya.hepsi") : text("sicil.turler." + sort.key)), lines("dosya.suzgec-aciklama")), k -> {
                sort = next(sort, k.isRightClick() ? -1 : 1);
                flip(viewer, 0);
            });
        }
        arrows(now, pages, to -> flip(viewer, to));
    }

    /** Yalnizca bu oyuncuda bulunan siniflar gezilir. */
    private Sort next(Sort from, int step) {
        List<Sort> have = new ArrayList<>();
        have.add(null);
        for (Sort s : Sort.values()) {
            if (marks.stream().anyMatch(m -> sort(plugin, m.kind) == s)) {
                have.add(s);
            }
        }
        return have.get(Math.floorMod(have.indexOf(from) + step, have.size()));
    }

    // ------------------------------------------------------------------ ihlaller

    private static CheckType type(String check) {
        return CHECKS.get(String.valueOf(check).toLowerCase(Locale.ROOT));
    }

    private static Material icon(String check) {
        CheckType t = type(check);
        return t == null ? Material.PAPER : material(t.category.icon, Material.PAPER);
    }

    private void violations(Player viewer) {
        for (int i = 0; i < page.rows.size() && i < SIZE; i++) {
            Log.Row r = page.rows.get(i);
            CheckType t = type(r.check);
            List<String> lore = new ArrayList<>();
            if (t != null) {
                lore.add(text("dosya.aciklama", "metin", t.description));
            }
            boolean first = true;
            for (String l : r.detail == null || r.detail.isEmpty() ? Collections.<String>emptyList() : wrapped(r.detail)) {
                lore.add(text(first ? "dosya.olcum" : "dosya.devam", "metin", l));
                first = false;
            }
            lore.addAll(lines("dosya.ihlal-bilgi", "ping", r.ping, "tps", String.format(Locale.ROOT, "%.1f", r.tps), "dunya", String.valueOf(r.world), "x", r.x, "y", r.y, "z", r.z,
                    "tarih", new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).format(new Date(r.time)), "once", ago(plugin, r.time)));
            long gone = plugin.log().expiry(r.time);
            if (gone > 0) {
                lore.add(text("dosya.silinecek", "tarih", Bans.date(gone)));
            }
            lore.addAll(lines(check == null ? "dosya.ihlal-tikla" : "dosya.ihlal-tikla-tek", "kontrol", r.check));
            set(slot(i), item(icon(r.check), text("dosya.ihlal-ad", "kontrol", r.check, "vl", Alerts.number(r.vl)), lore), k -> act(viewer, r, k));
        }
        if (page.rows.isEmpty()) {
            empty("dosya.ihlal-bos");
        } else {
            set(47, item(Material.HOPPER, check == null ? text("dosya.topla") : text("dosya.suzgec", "secim", text("dosya.secili-hile", "kontrol", check)), lines(check == null ? "dosya.topla-aciklama" : "dosya.suzgec-kaldir")), k -> {
                if (check != null) {
                    check = null;
                    turn(viewer, 1);
                } else {
                    grouped = true;
                    at = 0;
                    if (groups == null) {
                        fetch(viewer);
                    } else {
                        redraw(viewer);
                    }
                }
                Compat.sound(viewer, "ui.button.click", 0.7f, 1f);
            });
        }
        arrows(page.page - 1, page.pages, to -> {
            Compat.sound(viewer, "item.book.page_turn", 0.7f, 1f);
            turn(viewer, to + 1);
        });
    }

    private void act(Player viewer, Log.Row r, ClickType k) {
        if (k.isRightClick()) {
            if (check == null) {
                check = r.check;
                Compat.sound(viewer, "ui.button.click", 0.7f, 1.2f);
                turn(viewer, 1);
            }
            return;
        }
        World w = r.world == null ? null : Bukkit.getWorld(r.world);
        if (w == null) {
            plugin.messages().send(viewer, "dosya.dunya-yok", "dunya", String.valueOf(r.world));
            Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
            return;
        }
        viewer.closeInventory();
        Compat.teleport(viewer, new Location(w, r.x + 0.5, r.y, r.z + 0.5, viewer.getLocation().getYaw(), viewer.getLocation().getPitch()));
        plugin.messages().send(viewer, "dosya.isinlandin", "oyuncu", name, "kontrol", r.check, "dunya", w.getName(), "x", r.x, "y", r.y, "z", r.z);
    }

    private void byCheck(Player viewer) {
        List<Log.Group> all = groups == null ? Collections.emptyList() : groups;
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE), now = Math.min(at, pages - 1);
        for (int i = now * SIZE, n = 0; i < all.size() && n < SIZE; i++, n++) {
            Log.Group g = all.get(i);
            CheckType t = type(g.check);
            List<String> lore = new ArrayList<>();
            if (t != null) {
                lore.add(text("dosya.aciklama", "metin", t.description));
            }
            lore.addAll(lines("dosya.hile-bilgi", "adet", g.count, "vl", Alerts.number(g.worst), "tarih", Bans.date(g.last), "once", ago(plugin, g.last)));
            ItemStack icon = item(icon(g.check), text("dosya.hile-ad", "kontrol", g.check, "adet", g.count), lore);
            icon.setAmount(Math.max(1, Math.min(icon.getMaxStackSize(), g.count)));
            set(slot(n), icon, k -> {
                check = g.check;
                grouped = false;
                Compat.sound(viewer, "ui.button.click", 0.7f, 1.2f);
                turn(viewer, 1);
            });
        }
        if (all.isEmpty()) {
            empty("dosya.ihlal-bos");
        }
        set(47, glow(item(Material.HOPPER, text("dosya.liste"), lines("dosya.liste-aciklama"))), k -> {
            grouped = false;
            flip(viewer, 0);
        });
        arrows(now, pages, to -> flip(viewer, to));
    }

    // ------------------------------------------------------------------ yasak ve susturma

    private void penalties(Player viewer, List<Ban> found) {
        List<Ban> all = found == null ? Collections.emptyList() : found;
        long time = System.currentTimeMillis();
        int pages = Math.max(1, (all.size() + SIZE - 1) / SIZE), now = Math.min(at, pages - 1);
        for (int i = now * SIZE, n = 0; i < all.size() && n < SIZE; i++, n++) {
            Ban b = all.get(i);
            boolean on = b.active(time);
            List<String> lore = new ArrayList<>(lines("mute.gecmis-bilgi", plugin.mutes().args(b)));
            boolean self = b.removedBy == null || b.removedBy.equals(Ban.SELF);
            lore.add(on ? text("mute.gecmis-suruyor", plugin.mutes().args(b)) : self ? text("mute.gecmis-doldu")
                    : text("mute.gecmis-kaldirildi", "yetkili", b.removedBy, "nasil", b.removedReason.isEmpty() ? text("yasak.kaldirildi") : b.removedReason));
            if (!b.message.isEmpty()) {
                lore.addAll(MutesMenu.wrapped(plugin, b.message));
            }
            if (on) {
                lore.add("");
                lore.add(text("dosya.kaldir"));
            }
            set(slot(n), item(on ? Material.RED_DYE : Material.GRAY_DYE, text("mute.gecmis-ad", "sira", all.size() - i, "sebep", b.reason), lore), !on ? null : k -> lift(viewer, b, k));
        }
        if (all.isEmpty()) {
            empty(tab == Tab.BAN ? "dosya.ban-bos" : "dosya.mute-bos");
        }
        arrows(now, pages, to -> flip(viewer, to));
    }

    private void lift(Player viewer, Ban b, ClickType k) {
        // Yanlis tikla kalkmasin
        if (!k.isShiftClick() || busy) {
            Compat.sound(viewer, "block.note_block.bass", 1f, 0.6f);
            return;
        }
        Staff.Actor by = new Staff.Actor(viewer);
        String what = b.number() != 0 ? "#" + b.number() : b.address() ? b.ip : b.name;
        viewer.sendMessage((tab == Tab.BAN ? plugin.staff().unban(by, what, "") : plugin.staff().unmute(by, what, "")).text);
        if (tab == Tab.BAN) {
            bans = null;
        } else {
            mutes = null;
        }
        fetch(viewer);
    }
}
