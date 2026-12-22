package org.jestron.roseac.violation;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.api.RosePunishEvent;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Punishments.Kind;
import org.jestron.roseac.config.Punishments.Punishment;
import org.jestron.roseac.data.PlayerData;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Cezalari uygular: hazir kick/ban, konsol komutu, kademeli ceza ve ban dalgasi. */
public final class Punisher {

    private static final class Queued {
        Punishment punishment;
        Violations.Record record;
    }

    private final RoseAC plugin;
    private final Map<UUID, Queued> wave = new HashMap<>();
    private final Map<UUID, Long> recent = new HashMap<>();
    private long lastWave = System.currentTimeMillis();
    public final AtomicInteger total = new AtomicInteger();

    public Punisher(RoseAC plugin) {
        this.plugin = plugin;
    }

    void punish(PlayerData d, CheckType t, String name, Violations.Record r) {
        Punishment p = plugin.punishments().get(name);
        if (p == null) {
            plugin.getLogger().warning("cezalar.yml içinde tanımsız ceza: " + name + " (" + t.key() + ")");
            return;
        }
        synchronized (recent) {
            Long last = recent.get(d.id);
            long now = System.currentTimeMillis();
            if (last != null && now - last < 5000) {
                return;
            }
            recent.put(d.id, now);
            recent.values().removeIf(v -> now - v > 60_000);
        }
        RosePunishEvent e = new RosePunishEvent(d.player, t.key(), p.name);
        Bukkit.getPluginManager().callEvent(e);
        if (e.isCancelled()) {
            return;
        }
        Punishments all = plugin.punishments();
        if (all.escalate && p.name.equals(all.escalateFrom) && plugin.log().database()) {
            long since = System.currentTimeMillis() - all.escalateDays * 86_400_000L;
            plugin.log().punishments(r.uuid, p.name, since, count -> {
                Punishment next = count + 1 >= all.escalateCount ? all.get(all.escalateTo) : null;
                Sched.later(plugin, () -> apply(next == null ? p : next, r), 1);
            });
            return;
        }
        apply(p, r);
    }

    /** Ceza ayarindan bagimsiz, dogrudan atma (baglanti dogrulanamadi). Yine kayda ve Discord'a duser. */
    public void disconnect(PlayerData d, CheckType t, String text, String detail) {
        Violations.Record r = new Violations.Record(d, t, d.vl[t.ordinal()], plugin.checks().get(t), detail, plugin.health().tps());
        d.player.kickPlayer(text);
        report("kick", "Bağlantı doğrulanamadı", r, false);
    }

    private void apply(Punishment p, Violations.Record r) {
        UUID id = UUID.fromString(r.uuid);
        if (p.kind == Kind.BAN && plugin.punishments().wave) {
            Queued q = new Queued();
            q.punishment = p;
            q.record = r;
            synchronized (wave) {
                if (wave.putIfAbsent(id, q) != null) {
                    // Zaten sirada: her yakalanista yeniden duyurulmaz
                    return;
                }
            }
            report(p, r);
            return;
        }
        execute(p, r);
        report(p, r);
    }

    private void report(Punishment p, Violations.Record r) {
        report(p.name, p.reason, r, p.kind == Kind.BAN);
    }

    private void report(String name, String reason, Violations.Record r, boolean ban) {
        total.incrementAndGet();
        plugin.log().punishment(r, name, reason);
        String text = plugin.messages().text("bildirim.ceza", "oyuncu", r.player, "ceza", name, "kontrol", r.check, "vl", Alerts.number(r.vl));
        plugin.alerts().broadcast(text, r);
        plugin.getLogger().info(org.bukkit.ChatColor.stripColor(text) + " | " + r.detail);
        plugin.discord().punishment(r, name, reason, ban);
    }

    private void execute(Punishment p, Violations.Record r) {
        String duration = Punishments.format(p.duration);
        if (!p.commands.isEmpty() || p.kind == Kind.KOMUT) {
            Sched.later(plugin, () -> dispatch(p, r), 1);
        } else {
            String text;
            if (p.kind == Kind.BAN) {
                ban(p, r);
                text = plugin.messages().text("ban.mesaj", "sebep", p.reason, "sure", duration, "kontrol", r.check, "oyuncu", r.player);
            } else {
                text = plugin.messages().text("kick.mesaj", "sebep", p.reason, "kontrol", r.check, "oyuncu", r.player);
            }
            Player target = Bukkit.getPlayer(UUID.fromString(r.uuid));
            if (target != null) {
                Sched.later(plugin, () -> Sched.player(plugin, target, () -> target.kickPlayer(text)), 1);
            }
        }
        if (p.announce) {
            Compat.broadcast(plugin.messages().text("ban.duyuru", "oyuncu", r.player, "sebep", p.reason, "sure", duration));
        }
    }

    /** Dakikada bir cagrilir. */
    public void tickWave() {
        if (wave.isEmpty() || System.currentTimeMillis() - lastWave < plugin.punishments().waveMinutes * 60_000L) {
            return;
        }
        flushWave();
    }

    /** Sunucu kapanirken bekleyen banlar uygulanir; zamanlayici artik calismadigi icin dogrudan. */
    public void close() {
        List<Queued> list;
        synchronized (wave) {
            list = new ArrayList<>(wave.values());
            wave.clear();
        }
        for (Queued q : list) {
            try {
                if (q.punishment.commands.isEmpty()) {
                    ban(q.punishment, q.record);
                } else {
                    dispatch(q.punishment, q.record);
                }
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Bekleyen ban uygulanamadı: " + q.record.player + " (" + e.getMessage() + ")");
            }
        }
    }

    private static void ban(Punishment p, Violations.Record r) {
        Date until = p.duration > 0 ? new Date(System.currentTimeMillis() + p.duration) : null;
        Bukkit.getBanList(BanList.Type.NAME).addBan(r.player, p.reason, until, "RoseAC");
    }

    private static void dispatch(Punishment p, Violations.Record r) {
        for (String c : p.commands) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replaceFirst("^/", "")
                    .replace("{oyuncu}", r.player).replace("{uuid}", r.uuid).replace("{kontrol}", r.check).replace("{vl}", Alerts.number(r.vl))
                    .replace("{sebep}", p.reason).replace("{sure}", Punishments.format(p.duration)).replace("{ping}", String.valueOf(r.ping))
                    .replace("{sure-kisa}", Punishments.brief(p.duration)).replaceAll(" {2,}", " ").trim());
        }
    }

    /** Affedilen ya da elle yasaklanan oyuncu ban dalgasindan cikar. */
    boolean forget(String player) {
        synchronized (wave) {
            return wave.values().removeIf(q -> q.record.player.equalsIgnoreCase(player));
        }
    }

    /** Bekleyen banlari hemen uygular. */
    public int flushWave() {
        lastWave = System.currentTimeMillis();
        List<Queued> list;
        synchronized (wave) {
            list = new ArrayList<>(wave.values());
            wave.clear();
        }
        for (Queued q : list) {
            execute(q.punishment, q.record);
        }
        return list.size();
    }
}
