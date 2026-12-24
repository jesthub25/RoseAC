package org.jestron.roseac.chat;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerEditBookEvent;
import org.bukkit.inventory.meta.BookMeta;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.ChatRules;
import org.jestron.roseac.violation.Ban;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Susturulanlarin yazamamasi, kufur ve reklam filtresi, spam, kilit ve yavas mod. */
public final class ChatGuard implements Listener {

    /** Filtreye, kilide ve yavas moda takilmaz. */
    public static final String EXEMPT = "roseac.sohbet.muaf";
    public static final int MAX_SLOW = 300;
    /** Metni herkese giden komutlar. */
    private static final Set<String> LOUD = new HashSet<>(Arrays.asList("me", "eme", "action", "say", "teammsg", "tm"));
    /** Metni ikinci kelimeden baslayan ozel mesajlar. */
    private static final Set<String> WHISPERS = new HashSet<>(Arrays.asList("msg", "tell", "w", "m", "t", "whisper", "pm", "dm", "mesaj", "ozelmesaj", "fisilda", "fısılda", "emsg", "etell", "epm", "ewhisper"));
    private static final Set<String> REPLIES = new HashSet<>(Arrays.asList("r", "reply", "er", "ereply", "cevap", "yanit", "yanıt"));

    private final RoseAC plugin;
    private final Judge judge;
    private final Map<UUID, Talk> talks = new ConcurrentHashMap<>();
    /** Cezasi yazilmakta olanlar: arada gelen iletileri de gitmesin. */
    private final Map<UUID, Long> pending = new ConcurrentHashMap<>();
    private volatile boolean locked;
    private volatile int slow;

    public ChatGuard(RoseAC plugin) {
        this.plugin = plugin;
        this.judge = new Judge(plugin.getLogger());
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Sched.timer(plugin, () -> {
            long now = System.currentTimeMillis();
            talks.values().removeIf(t -> t.idle(now));
        }, 6000, 6000);
    }

    public void close() {
        judge.close();
    }

    private ChatRules rules() {
        return plugin.chatRules();
    }

    // ------------------------------------------------------------------ kilit ve yavas mod

    public boolean locked() {
        return locked;
    }

    public void lock(boolean on) {
        locked = on;
    }

    /** Iki ileti arasi saniye; 0 = kapali. */
    public int slow() {
        return slow;
    }

    public void slow(int seconds) {
        slow = Math.max(0, Math.min(MAX_SLOW, seconds));
    }

    /** Herkesin ekranindaki sohbeti yukari iter; yetkililerinki durur. */
    public void clear() {
        String[] blank = new String[120];
        Arrays.fill(blank, " ");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasPermission(EXEMPT)) {
                p.sendMessage(blank);
            }
        }
    }

    // ------------------------------------------------------------------ sohbet

    /** LOW: hile kontrolunun sohbeti ve giris eklentileri daha once calisir. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        String text = e.getMessage();
        if (plugin.staffChat().claims(p, text)) {
            return;
        }
        if (muted(p)) {
            e.setCancelled(true);
            return;
        }
        if (p.hasPermission(EXEMPT)) {
            return;
        }
        ChatRules r = rules();
        long now = System.currentTimeMillis();
        Talk talk = talks.computeIfAbsent(p.getUniqueId(), k -> new Talk());
        if (locked) {
            refuse(e, p, "sohbetkontrol.kilitli");
            return;
        }
        int wait = talk.left(now, slow);
        if (wait > 0) {
            refuse(e, p, "sohbetkontrol.yavas-bekle", "sure", wait);
            return;
        }
        if (filtered(p, text, r.swears, r.ads)) {
            e.setCancelled(true);
            return;
        }
        if (r.spam) {
            Talk.Verdict v = talk.check(now, text, r);
            if (v == Talk.Verdict.MUTE) {
                e.setCancelled(true);
                punish(p, r.spamMute, plugin.messages().plain("mute.sebep-spam"), text);
                return;
            }
            if (v != Talk.Verdict.OK) {
                refuse(e, p, v == Talk.Verdict.SAME ? "sohbetkontrol.ayni-mesaj" : "sohbetkontrol.cok-hizli");
                return;
            }
        }
        String calm = ChatFilter.calm(text, r.caps, r.capsMin);
        if (!calm.equals(text)) {
            e.setMessage(calm);
        }
        talk.sent(now);
        if (r.swears) {
            judge.ask(r, ChatColor.stripColor(text), w -> punish(p, w.ms, w.reason, text));
        }
    }

    private void refuse(Cancellable e, Player p, String key, Object... args) {
        e.setCancelled(true);
        plugin.messages().send(p, key, args);
    }

    /** Susturulmussa durumunu soyler. */
    private boolean muted(Player p) {
        Ban b = plugin.mutes().of(p);
        if (b != null) {
            plugin.mutes().tell(p, b);
            return true;
        }
        // Veritabani takilirsa oyuncu sonsuza dek sessiz kalmasin
        Long since = pending.get(p.getUniqueId());
        return since != null && System.currentTimeMillis() - since < 15_000L;
    }

    /** @return ileti gitmemeli */
    private boolean filtered(Player p, String raw, boolean swears, boolean ads) {
        String text = ChatColor.stripColor(raw);
        ChatRules r = rules();
        ChatFilter.Word w = swears ? r.filter.swear(text) : null;
        if (w != null) {
            punish(p, w.ms, w.reason, text);
            return true;
        }
        String ad = ads ? r.filter.ad(text) : null;
        if (ad == null) {
            return false;
        }
        if (r.adMute > 0) {
            punish(p, r.adMute, plugin.messages().plain("mute.sebep-reklam"), text);
            return true;
        }
        plugin.messages().send(p, "sohbetkontrol.reklam");
        Talk talk = talks.computeIfAbsent(p.getUniqueId(), k -> new Talk());
        long now = System.currentTimeMillis();
        if (now - talk.told > 10_000L) {
            talk.told = now;
            plugin.staff().news("sohbetkontrol.reklam-haber", "oyuncu", p.getName(), "mesaj", cut(text));
        }
        return true;
    }

    private static String cut(String s) {
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    /** Kendiliginden susturma; tekrarladikca suresi artar. */
    private void punish(Player p, long ms, String reason, String text) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        Long since = pending.get(id);
        if (plugin.mutes().of(p) != null || since != null && now - since < 15_000L) {
            return;
        }
        pending.put(id, now);
        String name = p.getName();
        plugin.mutes().repeats(name, reason, rules().memory, before -> {
            if (!plugin.isEnabled()) {
                return;
            }
            Sched.later(plugin, () -> {
                try {
                    plugin.staff().autoMute(id, name, rules().grown(ms, before), reason, cut(text));
                } finally {
                    pending.remove(id);
                }
            }, 1);
        });
    }

    // ------------------------------------------------------------------ komut, tabela, kitap

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String[] a = e.getMessage().trim().split("\\s+", 2);
        String name = a[0].toLowerCase(Locale.ROOT).replaceFirst("^/", "");
        name = name.substring(name.indexOf(':') + 1);
        ChatRules r = rules();
        if (r.mutedCommands.contains(name) && muted(p)) {
            e.setCancelled(true);
            return;
        }
        boolean loud = LOUD.contains(name), whisper = WHISPERS.contains(name) || REPLIES.contains(name);
        if (a.length < 2 || !loud && !whisper || p.hasPermission(EXEMPT)) {
            return;
        }
        if (loud && locked) {
            refuse(e, p, "sohbetkontrol.kilitli");
            return;
        }
        String text = a[1];
        if (WHISPERS.contains(name)) {
            // Ilk kelime oyuncu adi
            String[] parts = text.split("\\s+", 2);
            text = parts.length < 2 ? "" : parts[1];
        }
        if (filtered(p, text, r.swears && (loud || r.swearWhispers), r.ads && (loud || r.adWhispers))) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSign(SignChangeEvent e) {
        written(e.getPlayer(), String.join(" ", lines(e.getLines())), e);
    }

    private static List<String> lines(String[] all) {
        return Arrays.asList(Arrays.stream(all).map(s -> s == null ? "" : s).toArray(String[]::new));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBook(PlayerEditBookEvent e) {
        BookMeta m = e.getNewBookMeta();
        written(e.getPlayer(), (m.hasTitle() ? m.getTitle() : "") + " " + String.join(" ", m.getPages()), e);
    }

    private void written(Player p, String text, Cancellable e) {
        ChatRules r = rules();
        if (r.mutedWriting && !text.trim().isEmpty() && muted(p) || !p.hasPermission(EXEMPT) && filtered(p, text, r.swears && r.swearWriting, r.ads && r.swearWriting)) {
            e.setCancelled(true);
        }
    }
}
