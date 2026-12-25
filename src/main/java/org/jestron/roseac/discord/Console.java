package org.jestron.roseac.discord;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandMap;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.locks.ReentrantLock;

/** Discord'dan konsol: komutu gercek konsol olarak calistirir, ciktisini yakalar, istenirse butun konsolu kanala akitir. */
final class Console {

    /** Calisan komutun sonucu. */
    static final class Output {
        /** Boyle bir komut var mi. */
        boolean known = true;
        String error = "";
        final List<String> lines = new ArrayList<>();
    }

    private static final int BUFFER = 500;
    /** Komut bitince ciktisi gelmeyenler (arka planda calisan eklentiler) icin en uzun bekleme. */
    private static final long LATE = 2500L;

    private final RoseAC plugin;
    private Tap tap;
    /** Yazildigi gibi bekleyen satirlar. */
    private final Deque<Tap.Line> stream = new ArrayDeque<>();
    /** Bicimlenmis, siradaki iletiye sigmamis satirlar; yalniz botun is parcaciginda. */
    private final Deque<String> ready = new ArrayDeque<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
    private int skipped;
    private volatile List<Tap.Line> capture;
    /** Ayni anda tek komut. tune() bunu beklemez: Discord'dan "roseac yenile" yazilinca ana is parcacigi kilitlenirdi. */
    private final ReentrantLock one = new ReentrantLock();

    Console(RoseAC plugin) {
        this.plugin = plugin;
    }

    /** Ayarlara gore konsolu dinlemeye baslar ya da birakir. */
    synchronized void tune(boolean on) {
        if (on && tap == null) {
            tap = Tap.open(this::heard);
            if (tap == null) {
                plugin.getLogger().warning("Discord: bu sunucunun konsol kaydı dinlenemiyor, komut çıktıları gösterilemeyecek.");
            }
        } else if (!on && tap != null) {
            tap.close();
            tap = null;
        }
    }

    private List<String> secrets() {
        Settings s = plugin.settings();
        return Arrays.asList(s.botToken, s.mysqlPassword, s.alertWebhook, s.punishWebhook, s.banWebhook, s.muteWebhook, plugin.vpnRules().key, plugin.vpnRules().spareKey, plugin.chatRules().key);
    }

    private void heard(Tap.Line l) {
        List<Tap.Line> c = capture;
        if (c != null) {
            synchronized (c) {
                if (c.size() < 2000) {
                    c.add(l);
                }
            }
        }
        if (plugin.settings().consoleChannel.isEmpty()) {
            return;
        }
        // Satiri cogu zaman ana is parcacigi yazar: bicimleme ve gizleme botun is parcaciginda
        synchronized (stream) {
            if (stream.size() >= BUFFER) {
                stream.poll();
                skipped++;
            }
            stream.add(l);
        }
    }

    private void shape(Tap.Line l) {
        Settings s = plugin.settings();
        String name = l.logger == null ? "" : l.logger.substring(l.logger.lastIndexOf('.') + 1);
        boolean own = !name.isEmpty() && l.logger.indexOf('.') < 0 && !name.equals("Minecraft") && !l.text.startsWith("[");
        String text = clock.format(new Date(l.time)) + (l.level.equals("INFO") ? " " : " [" + l.level + "] ")
                + (own ? "[" + name + "] " : "") + Policy.tidy(Look.cut(l.text, 6000), s.hideIp, secrets());
        for (String line : text.split("\n")) {
            ready.add(Look.cut(line, 600));
        }
    }

    /** Konsol kanalina gidecek sonraki ileti; yoksa null. */
    String next() {
        StringBuilder b = new StringBuilder();
        synchronized (stream) {
            if (skipped > 0) {
                b.append("... ").append(skipped).append(" satır atlandı\n");
                skipped = 0;
            }
        }
        while (true) {
            if (ready.isEmpty()) {
                Tap.Line l;
                synchronized (stream) {
                    l = stream.poll();
                }
                if (l == null) {
                    break;
                }
                shape(l);
            }
            if (!ready.isEmpty()) {
                if (b.length() + ready.peek().length() >= 1900) {
                    break;
                }
                b.append(ready.poll()).append('\n');
            }
        }
        return b.toString().trim().isEmpty() ? null : Policy.box(b.toString().trim());
    }

    // ------------------------------------------------------------------ komutlar

    private static CommandMap map() {
        try {
            Object m = Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            return m instanceof CommandMap ? (CommandMap) m : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static String real(String label) {
        CommandMap m = map();
        Command c = m == null ? null : m.getCommand(label);
        return c == null ? null : c.getName();
    }

    /** @return calismama nedeni; calisabilirse null */
    String refuse(String command) {
        Settings s = plugin.settings();
        List<String> names = Policy.names(command, Console::real);
        String rule = Policy.match(command, names, s.consoleDenied);
        if (rule != null) {
            return "`" + rule + "` Discord'dan çalıştırılamaz (config.yml > discord.konsol.yasakli).";
        }
        if (!s.consoleAllowed.isEmpty() && Policy.match(command, names.subList(0, Math.min(1, names.size())), s.consoleAllowed) == null) {
            return "Yalnızca izinli komutlar çalışır: " + Look.plain(Look.cut(String.join(", ", s.consoleAllowed), 500));
        }
        return null;
    }

    boolean risky(String command) {
        return Policy.match(command, Policy.names(command, Console::real), plugin.settings().consoleConfirm) != null;
    }

    /** Sunucuyu durduran komut: cevap once gitmeli. */
    static boolean last(String command) {
        return Policy.match(command, Policy.names(command, Console::real), Arrays.asList("stop", "restart", "end")) != null;
    }

    /** Konsoldaki sekme tusu gibi; ana is parcaciginda. */
    List<String> complete(String typed) {
        CommandMap m = map();
        String line = typed.replaceFirst("^/+", "");
        if (m == null) {
            return Collections.emptyList();
        }
        List<String> found;
        try {
            found = m.tabComplete(Bukkit.getConsoleSender(), line);
        } catch (RuntimeException | LinkageError e) {
            found = null;
        }
        String head = line.substring(0, line.lastIndexOf(' ') + 1);
        List<String> out = new ArrayList<>();
        if (!line.trim().isEmpty()) {
            out.add(line.trim());
        }
        if (found != null) {
            for (String f : found) {
                String full = head + f.replaceFirst("^/", "");
                if (full.length() <= 100 && !out.contains(full) && (head.isEmpty() ? !f.contains(":") : true) && refuse(full) == null) {
                    out.add(full);
                }
                if (out.size() >= 25) {
                    break;
                }
            }
        }
        return out;
    }

    /** Sonucu beklenmeyen komut (sunucuyu durduranlar). */
    void fire(String command) {
        Sched.later(plugin, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), Policy.clean(command)), 1);
    }

    /** Komutu calistirir ve ciktisini bekler. Ayni anda tek komut: ciktilar karismasin. */
    Output run(String command) throws InterruptedException, ExecutionException, TimeoutException {
        String line = Policy.clean(command);
        List<Tap.Line> heard = new ArrayList<>();
        CompletableFuture<Output> f = new CompletableFuture<>();
        String[] thread = {""};
        long[] time = new long[2];
        if (!one.tryLock(60, TimeUnit.SECONDS)) {
            throw new TimeoutException("onceki komut bitmedi");
        }
        capture = heard;
        try {
            Sched.later(plugin, () -> {
                Output o = new Output();
                thread[0] = Thread.currentThread().getName();
                time[0] = System.currentTimeMillis();
                try {
                    o.known = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), line);
                } catch (CommandException e) {
                    o.error = String.valueOf(e.getCause() == null ? e.getMessage() : e.getCause());
                } catch (RuntimeException | LinkageError e) {
                    o.error = e.toString();
                }
                time[1] = System.currentTimeMillis();
                f.complete(o);
            }, 1);
            Output o = f.get(30, TimeUnit.SECONDS);
            // Kayit sistemi baska is parcaciginda yaziyor olabilir
            Thread.sleep(150);
            collect(heard, o, thread[0], time[0], time[1]);
            long until = System.currentTimeMillis() + LATE;
            int seen = 0;
            while (o.lines.isEmpty() && o.known && o.error.isEmpty() && System.currentTimeMillis() < until) {
                Thread.sleep(250);
                int n;
                synchronized (heard) {
                    n = heard.size();
                }
                if (n > 0 && n == seen) {
                    collect(heard, o, null, time[0], Long.MAX_VALUE);
                }
                seen = n;
            }
            return o;
        } finally {
            capture = null;
            one.unlock();
        }
    }

    /** @param thread null: her is parcacigindan */
    private void collect(List<Tap.Line> heard, Output o, String thread, long from, long to) {
        Settings s = plugin.settings();
        synchronized (heard) {
            for (Tap.Line l : heard) {
                if (l.time >= from && l.time <= to && (thread == null || thread.equals(l.thread))) {
                    o.lines.addAll(Arrays.asList(Policy.tidy(l.text, s.hideIp, secrets()).split("\n")));
                }
            }
        }
    }
}
