package org.jestron.roseac.violation;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntConsumer;

/** Susturulan oyuncular. Sohbet denetimi yalniz bellege bakar. */
public final class Mutes extends Ledger {

    /** Filtrenin verdigi susturmalarin kaynagi. */
    public static final String FILTER = "Sohbet filtresi";

    public Mutes(RoseAC plugin) {
        super(plugin, BanTable.MUTES, "Susturma");
        start();
    }

    /** Oyuncunun susturmasi; yoksa null. Her is parcacigindan. */
    public Ban of(Player p) {
        String uuid = p.getUniqueId().toString();
        Ban b = book.player(uuid, p.getName(), System.currentTimeMillis());
        if (b != null && !b.known()) {
            book.learn(b, uuid);
            dirty.put(b, null);
        }
        return b;
    }

    /** Son sureler icinde kac kez kendiliginden susturuldu; sonuc susturma is parcaciginda gelir. */
    public void repeats(String name, String reason, long memory, IntConsumer result) {
        long since = memory <= 0 ? 0 : System.currentTimeMillis() - memory;
        history(name, all -> {
            int n = 0;
            for (Ban b : all == null ? new ArrayList<Ban>() : all) {
                // Yetkilinin kaldirdigi susturma yanlistir: suresi artmasin
                boolean lifted = b.removedBy != null && !b.removedBy.equals(Ban.SELF);
                n += b.source.equals(FILTER) && b.time >= since && !lifted && b.reason.equalsIgnoreCase(reason) ? 1 : 0;
            }
            result.accept(n);
        });
    }

    @Override
    void arrived(Ban b) {
        Player p = online(b);
        if (p != null) {
            tell(p, b);
        }
    }

    @Override
    void ended(Ban b) {
        Player p = online(b);
        if (p != null) {
            plugin.messages().send(p, "mute.bitti");
        }
    }

    @Override
    void lapsed(Ban b) {
        plugin.discord().unmute(b, true);
    }

    static Player online(Ban b) {
        try {
            Player p = b.known() ? Bukkit.getPlayer(UUID.fromString(b.uuid)) : null;
            return p != null ? p : Bukkit.getPlayerExact(b.name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Susturulan oyuncuya durumu. */
    public void tell(Player p, Ban b) {
        plugin.messages().send(p, "mute.susturuldun", args(b));
    }

    public Object[] args(Ban b) {
        String none = plugin.messages().text("yasak.suresiz");
        long left = b.left(System.currentTimeMillis());
        return new Object[]{"no", b.number(), "oyuncu", b.name, "yetkili", b.by, "tarih", Bans.date(b.time), "kaynak", b.source, "bitis", b.until == 0 ? none : Bans.date(b.until),
                "sure", b.until == 0 ? none : Punishments.format(b.length()), "kalan", b.until == 0 ? none : remaining(left), "sebep", b.reason};
    }

    /** Son saniyelerde "0 saniye" yazmasin. */
    static String remaining(long ms) {
        return Punishments.format(ms < 60_000L ? Math.max(1000L, (ms + 999) / 1000 * 1000) : ms);
    }

    void place(Ban b) {
        add(b, null);
        Player p = online(b);
        if (p != null) {
            Sched.player(plugin, p, () -> tell(p, b));
        }
    }

    // ------------------------------------------------------------------ MutePlugin'den gecis

    @Override
    void opened(BanTable t) throws SQLException {
        File old = new File(plugin.getDataFolder().getParentFile(), "MutePlugin/mutes.db");
        // Eklenti hala calisiyorsa kayitlari degisebilir: jar'i silinince alinir
        if (!old.isFile() || !t.empty() || Bukkit.getPluginManager().getPlugin("MutePlugin") != null) {
            return;
        }
        try {
            List<Ban> all = read(old);
            for (Ban b : all) {
                t.save(b);
            }
            if (!all.isEmpty()) {
                plugin.getLogger().info("MutePlugin'den " + all.size() + " susturma kaydı RoseAC'ye alındı.");
            }
        } catch (SQLException | ClassNotFoundException e) {
            plugin.getLogger().warning("MutePlugin kayıtları okunamadı: " + e.getMessage());
        }
    }

    /** Eski dosya degistirilmez. */
    static List<Ban> read(File file) throws SQLException, ClassNotFoundException {
        Class.forName("org.sqlite.JDBC");
        List<Ban> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath()); Statement s = c.createStatement()) {
            try (ResultSet r = s.executeQuery("SELECT player_uuid, player_name, muted_by, reason, mute_time, expire_time, trigger_message, unmuted_by, unmute_time, unmute_reason FROM mute_history ORDER BY id")) {
                while (r.next()) {
                    Ban b = row(r);
                    String why = r.getString(10), by = r.getString(8);
                    b.removedAt = r.getLong(9) > 0 ? r.getLong(9) : b.until;
                    b.removedBy = "expired".equals(why) || by == null ? Ban.SELF : by;
                    b.removedReason = "expired".equals(why) ? EXPIRED : "replaced".equals(why) ? "Yerine yenisi verildi" : "";
                    out.add(b);
                }
            }
            try (ResultSet r = s.executeQuery("SELECT player_uuid, player_name, muted_by, reason, mute_time, expire_time, trigger_message FROM active_mutes ORDER BY id")) {
                while (r.next()) {
                    Ban b = row(r);
                    if (b.until <= now) {
                        b.removedBy = Ban.SELF;
                        b.removedAt = b.until;
                        b.removedReason = EXPIRED;
                    }
                    out.add(b);
                }
            }
        }
        return out;
    }

    private static Ban row(ResultSet r) throws SQLException {
        String by = String.valueOf(r.getString(3)), text = r.getString(7);
        boolean auto = by.equals("Sunucu");
        long time = r.getLong(5);
        Ban b = new Ban(r.getString(1), r.getString(2), "", String.valueOf(r.getString(4)), auto ? Ban.SELF : by, auto ? FILTER : "MutePlugin", time, Math.max(1, r.getLong(6) - time));
        b.message = text == null ? "" : text;
        return b;
    }
}
