package org.jestron.roseac;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;
import org.jestron.roseac.chat.ChatGuard;
import org.jestron.roseac.check.CheckType;
import org.jestron.roseac.command.AreaCommand;
import org.jestron.roseac.command.Commands;
import org.jestron.roseac.command.FightCommand;
import org.jestron.roseac.command.ControlCommand;
import org.jestron.roseac.command.ReportCommand;
import org.jestron.roseac.command.RoseCommand;
import org.jestron.roseac.command.ToolCommand;
import org.jestron.roseac.command.TicketCommand;
import org.jestron.roseac.command.VpnCommand;
import org.jestron.roseac.compat.ClientName;
import org.jestron.roseac.compat.Compat;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.compat.ServerVersion;
import org.jestron.roseac.config.BanRules;
import org.jestron.roseac.config.ChatRules;
import org.jestron.roseac.config.Checks;
import org.jestron.roseac.config.Guide;
import org.jestron.roseac.config.Messages;
import org.jestron.roseac.config.Punishments;
import org.jestron.roseac.config.Penalties;
import org.jestron.roseac.config.Settings;
import org.jestron.roseac.config.FightRules;
import org.jestron.roseac.config.LimitRules;
import org.jestron.roseac.config.TicketRules;
import org.jestron.roseac.config.VpnRules;
import org.jestron.roseac.config.YamlEditor;
import org.jestron.roseac.control.Controls;
import org.jestron.roseac.control.Rules;
import org.jestron.roseac.data.PlayerData;
import org.jestron.roseac.data.Sessions;
import org.jestron.roseac.discord.Discord;
import org.jestron.roseac.discord.Skin;
import org.jestron.roseac.fight.Fights;
import org.jestron.roseac.gui.MenuListener;
import org.jestron.roseac.listener.ChatListener;
import org.jestron.roseac.listener.OffHandListener;
import org.jestron.roseac.listener.PlayerListener;
import org.jestron.roseac.listener.ServerListener;
import org.jestron.roseac.listener.WorldListener;
import org.jestron.roseac.net.Connection;
import org.jestron.roseac.net.Injector;
import org.jestron.roseac.server.Countdown;
import org.jestron.roseac.server.Gate;
import org.jestron.roseac.server.OpWatch;
import org.jestron.roseac.server.Duty;
import org.jestron.roseac.server.Reports;
import org.jestron.roseac.server.State;
import org.jestron.roseac.server.StaffChat;
import org.jestron.roseac.server.Support;
import org.jestron.roseac.server.Vpn;
import org.jestron.roseac.vanish.Vanish;
import org.jestron.roseac.vanish.VanishOption;
import org.jestron.roseac.vanish.VanishRules;
import org.jestron.roseac.violation.Alerts;
import org.jestron.roseac.violation.Bans;
import org.jestron.roseac.violation.Limits;
import org.jestron.roseac.violation.Log;
import org.jestron.roseac.violation.Mutes;
import org.jestron.roseac.violation.Punisher;
import org.jestron.roseac.violation.Staff;
import org.jestron.roseac.violation.Violations;
import org.jestron.roseac.violation.Watch;
import org.jestron.roseac.world.BukkitWorldView;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

/** Eklentinin giris noktasi: ayarlar, oyuncu verileri ve ana dongu. */
public final class RoseAC extends JavaPlugin {

    private final Map<UUID, PlayerData> players = new ConcurrentHashMap<>();
    private final Map<Integer, Player> entities = new ConcurrentHashMap<>();
    private final WorldEvents world = new WorldEvents();

    private volatile Settings settings;
    private volatile Checks checks;
    private volatile Map<String, Checks> levels;
    private volatile Guide guide;
    private volatile Sessions sessions;
    private volatile Punishments punishments;
    private volatile Messages messages;
    private volatile Rules rules;
    private volatile BanRules banRules;
    private volatile VanishRules vanishRules;
    private volatile ChatRules chatRules;
    private volatile Penalties penalties;
    private volatile VpnRules vpnRules;
    private volatile TicketRules ticketRules;
    private volatile LimitRules limitRules;
    private volatile FightRules fightRules;
    private volatile Skin skin;
    private volatile Log log;
    private Discord discord;
    private volatile Health health;
    private Violations violations;
    private Alerts alerts;
    private Punisher punisher;
    private Staff staff;
    private Watch watch;
    private Stats stats;
    private State state;
    private Gate gate;
    private Countdown countdown;
    private OpWatch opWatch;
    private Reports reports;
    private Controls controls;
    private Bans bans;
    private Vanish vanish;
    private Commands commands;
    private ChatListener chat;
    private StaffChat staffChat;
    private Mutes mutes;
    private ChatGuard chatGuard;
    private Duty duty;
    private Vpn vpn;
    private Support support;
    private Limits limits;
    private Fights fights;

    private final List<Connection> pinged = new ArrayList<>();
    private long lastError;
    private int ticks;

    @Override
    public void onLoad() {
        Compat.askViaForPings();
    }

    @Override
    public void onEnable() {
        if (ServerVersion.CODE < 1600) {
            getLogger().severe("RoseAC 1.16 ve üstü sunucularda çalışır.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            BukkitWorldView.init(getResource("carpisma-1.16.txt"), getResource("yeni-bloklar.txt"));
            loadFiles();
        } catch (IOException | InvalidConfigurationException e) {
            getLogger().log(Level.SEVERE, "Ayar dosyaları okunamadı, eklenti kapatılıyor.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        health = new Health(settings.minTps);
        sessions = new Sessions();
        log = new Log(this, settings);
        violations = new Violations(this);
        alerts = new Alerts(this);
        punisher = new Punisher(this);
        staff = new Staff(this);
        watch = new Watch(this);
        stats = new Stats(new File(getDataFolder(), "istatistik.csv"));
        state = new State(new File(getDataFolder(), "durum.yml"), getLogger());
        limits = new Limits(this);
        gate = new Gate(this);
        countdown = new Countdown(this);
        opWatch = new OpWatch(this);
        reports = new Reports(this);
        vpn = new Vpn(this);
        support = new Support(this);
        discord = new Discord(this);
        bans = new Bans(this);
        listenChat();
        vanish = new Vanish(this);
        controls = new Controls(this);
        staffChat = new StaffChat(this);
        mutes = new Mutes(this);
        chatGuard = new ChatGuard(this);
        duty = new Duty(this);
        fights = new Fights(this);

        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new OffHandListener(this), this);
        getServer().getPluginManager().registerEvents(support, this);
        getServer().getPluginManager().registerEvents(new WorldListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(this), this);
        getServer().getPluginManager().registerEvents(new ServerListener(this), this);
        command(new RoseCommand(this), "roseac");
        command(new ReportCommand(this), "rapor", "rapormenu");
        command(new ControlCommand(this), "kontrol", "itiraf", "temiz");
        command(new AreaCommand(this), "kontrolalani");
        command(staffChat, "yetkilisohbet", "yetkililer");
        command(new ToolCommand(this), "sohbet", "ceza", "yetkilikontrol");
        command(new VpnCommand(this), "vpn");
        command(new TicketCommand(this), "destek");
        command(new FightCommand(this), "savas");
        commands = new Commands(this);
        commands.register();
        if (!staff.foreign()) {
            bans.adopt();
        }
        if (!Connection.canPing()) {
            getLogger().warning("Gecikme paketi bu sunucu yazılımında bulunamadı: gecikme telafisi olmadan çalışılacak.");
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            add(p);
            alerts.join(p);
        }
        Sched.timer(this, this::tick, 1, 1);
        Sched.later(this, discord::start, 20);
        int active = activeChecks();
        Rose.banner(getDescription().getVersion(), active + " kontrol, düzey " + checks.level + (settings.onlyAlert ? ", yalnızca bildirim" : ""));
        getLogger().info("RoseAC etkin: " + active + " kontrol, düzey " + checks.level + ", sunucu " + ClientName.of(ServerVersion.protocol())
                + (Sched.FOLIA ? ", Folia" : "") + (settings.onlyAlert ? ", yalnızca bildirim modu" : ""));
    }

    @Override
    public void onDisable() {
        if (punisher != null) {
            // Bekleyen ban dalgasi yeniden baslatmayla kaybolmasin
            punisher.close();
        }
        MenuListener.closeAll();
        if (vanish != null) {
            vanish.close();
        }
        if (controls != null) {
            controls.close();
        }
        if (fights != null) {
            fights.close();
        }
        if (watch != null) {
            watch.close();
        }
        for (PlayerData d : players.values()) {
            d.closed = true;
            d.net.detach();
        }
        players.clear();
        entities.clear();
        Connection.PLAYERS.clear();
        if (bans != null) {
            bans.close();
        }
        if (mutes != null) {
            mutes.close();
        }
        if (chatGuard != null) {
            chatGuard.close();
        }
        if (duty != null) {
            duty.save();
        }
        if (vpn != null) {
            vpn.close();
        }
        if (log != null) {
            log.close();
        }
        if (discord != null) {
            discord.close();
        }
        if (state != null) {
            // Panel iletisinin numarasi en son kapanista degisebilir
            state.save();
            stats.save();
        }
    }

    private void command(TabExecutor to, String... names) {
        for (String n : names) {
            PluginCommand c = getCommand(n);
            if (c != null) {
                c.setExecutor(to);
                c.setTabCompleter(to);
            }
        }
    }

    /** Sohbet dinleyicisi yalniz gerektiginde. */
    private void listenChat() {
        if (settings.chatOut && chat == null) {
            chat = new ChatListener(this);
            getServer().getPluginManager().registerEvents(chat, this);
        } else if (!settings.chatOut && chat != null) {
            HandlerList.unregisterAll(chat);
            chat = null;
        }
    }

    private void loadFiles() throws IOException, InvalidConfigurationException {
        // Once hepsi okunur; biri bozuksa eskiler korunur.
        Settings s = Settings.load(this);
        Messages m = Messages.load(this);
        Punishments p = Punishments.load(this);
        Guide g = Guide.load(this);
        Rules r = Rules.load(this);
        BanRules b = BanRules.load(this);
        VanishRules v = VanishRules.load(this);
        ChatRules c = ChatRules.load(this);
        Penalties menu = Penalties.load(this);
        VpnRules gate = VpnRules.load(this);
        TicketRules help = TicketRules.load(this);
        LimitRules caps = LimitRules.load(this);
        FightRules fight = FightRules.load(this);
        Skin look = Skin.load(this);
        Map<String, Checks> all = Checks.loadAll(getDataFolder(), this::getResource);
        Checks k = all.get(s.level);
        if (k == null) {
            getLogger().warning("config.yml: koruma-duzeyi bulunamadı, orta kullanılıyor: duzeyler/" + s.level + ".yml");
            k = all.get("orta");
        }
        for (CheckType t : CheckType.ALL) {
            String name = k.get(t).punishment;
            if (!name.equals("yok") && p.get(name) == null) {
                getLogger().warning("duzeyler/" + k.level + ".yml: " + t.key() + " için tanımsız ceza: " + name);
            }
        }
        settings = s;
        levels = all;
        guide = g;
        rules = r;
        banRules = b;
        vanishRules = v;
        chatRules = c;
        penalties = menu;
        vpnRules = gate;
        ticketRules = help;
        limitRules = caps;
        fightRules = fight;
        skin = look;
        messages = m;
        punishments = p;
        checks = k;
    }

    /** Sohbet yasagi kapatilmadan onceki isaret; yeniden yasaklaninca geri gelir. */
    private String chatMark = "!";

    /** Vanish ayarlarini dosyaya yazar ve hemen uygular. @return basarili mi; degilse eskiler gecerli kalir */
    public synchronized boolean saveVanish(Map<VanishOption, Boolean> values) {
        Path f = new File(getDataFolder(), "vanish.yml").toPath();
        try {
            if (!vanishRules.chatMark().isEmpty()) {
                chatMark = vanishRules.chatMark();
            }
            // Dosya elle bozulduysa uzerine yazilmaz
            VanishRules.load(this);
            Files.write(f, VanishRules.write(Files.readAllLines(f, StandardCharsets.UTF_8), values, chatMark), StandardCharsets.UTF_8);
            vanishRules = VanishRules.load(this);
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().warning("vanish.yml yazılamadı, eski ayarlar geçerli: " + e.getMessage());
            return false;
        }
        vanish.reload();
        return true;
    }

    /** VPN engelinin modunu vpn.yml dosyasina yazar. @return basarili mi */
    public synchronized boolean vpnMode(VpnRules.Mode mode) {
        Path f = new File(getDataFolder(), "vpn.yml").toPath();
        try {
            // Dosya elle bozulduysa uzerine yazilmaz
            VpnRules.load(this);
            Files.write(f, YamlEditor.setTop(Files.readAllLines(f, StandardCharsets.UTF_8), "mod", mode.name().toLowerCase(Locale.ENGLISH).replace('ı', 'i')), StandardCharsets.UTF_8);
            vpnRules = VpnRules.load(this);
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().warning("vpn.yml yazılamadı, eski ayarlar geçerli: " + e.getMessage());
            return false;
        }
        return true;
    }

    /** Destek ayarini destek.yml dosyasina yazar. @param topic ust seviye ayarsa null. @return basarili mi */
    public synchronized boolean saveTicket(String topic, String key, String value) {
        Path f = new File(getDataFolder(), "destek.yml").toPath();
        try {
            // Dosya elle bozulduysa uzerine yazilmaz
            TicketRules.load(this);
            Files.write(f, TicketRules.write(Files.readAllLines(f, StandardCharsets.UTF_8), topic, key, value), StandardCharsets.UTF_8);
            ticketRules = TicketRules.load(this);
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().warning("destek.yml yazılamadı, eski ayarlar geçerli: " + e.getMessage());
            return false;
        }
        return true;
    }

    /** @return basarili mi; basarisizsa eski ayarlar gecerli kalir */
    public boolean reload() {
        try {
            loadFiles();
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().log(Level.WARNING, "Ayarlar okunamadı, eskiler korunuyor: " + e.getMessage());
            return false;
        }
        Log oldLog = log;
        log = new Log(this, settings);
        vpn.retry();
        discord.reload();
        bans.reload();
        mutes.reload();
        listenChat();
        staffChat.listen();
        vanish.reload();
        fights.reload();
        commands.settle(false);
        health = new Health(settings.minTps);
        Thread t = new Thread(oldLog::close, "RoseAC-kapanis");
        t.start();
        for (PlayerData d : players.values()) {
            d.net.packetLimit = settings.packetLimit;
        }
        calm();
        return true;
    }

    public int activeChecks() {
        return checks.active();
    }

    /** Koruma duzeyini degistirir ve config.yml dosyasina yazar. */
    public void level(String name) throws IOException {
        Checks k = levels.get(name);
        if (k == null) {
            throw new IOException("Böyle bir düzey yok: " + name);
        }
        Settings.saveLevel(this, name);
        checks = k;
        calm();
    }

    /** Hazir bir duzeyi fabrika ayarina dondurur. */
    public void resetLevel(String name) throws IOException, InvalidConfigurationException {
        Checks.reset(getDataFolder(), this::getResource, name);
        Map<String, Checks> all = Checks.loadAll(getDataFolder(), this::getResource);
        checks = all.getOrDefault(checks.level, all.get("orta"));
        levels = all;
        calm();
    }

    private void calm() {
        for (PlayerData d : players.values()) {
            d.calm();
        }
    }

    // ------------------------------------------------------------------ oyuncular

    public void add(Player p) {
        PlayerData old = players.remove(p.getUniqueId());
        if (old != null) {
            old.closed = true;
            old.net.detach();
            if (old.task != null) {
                old.task.cancel();
            }
        }
        try {
            entities.put(p.getEntityId(), p);
            Connection.PLAYERS.add(p.getEntityId());
            Connection net = Injector.inject(p, this::error);
            net.packetLimit = settings.packetLimit;
            PlayerData d = new PlayerData(this, p, net);
            players.put(p.getUniqueId(), d);
            sessions.restore(this, d);
            if (Sched.FOLIA) {
                d.task = Sched.playerTimer(this, p, () -> {
                    long start = System.nanoTime();
                    run(d);
                    work.addAndGet(System.nanoTime() - start);
                });
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // NPC gibi gercek baglantisi olmayan oyuncular
            error(e);
        }
    }

    public void remove(Player p) {
        PlayerData d = players.remove(p.getUniqueId());
        entities.entrySet().removeIf(e -> {
            if (!e.getValue().getUniqueId().equals(p.getUniqueId())) {
                return false;
            }
            // Dogma sonrasi numara degisebilir: eskileri de silinir
            Connection.PLAYERS.remove(e.getKey());
            return true;
        });
        Connection.PLAYERS.remove(p.getEntityId());
        if (d != null) {
            sessions.save(d);
            d.closed = true;
            d.net.detach();
            if (d.task != null) {
                d.task.cancel();
            }
            for (PlayerData o : players.values()) {
                o.forget(p.getEntityId());
            }
        }
    }

    /** Folia: bolgelerin bu tikte harcadigi toplam sure. */
    private final AtomicLong work = new AtomicLong();

    private void tick() {
        health.tick();
        if (++ticks % 1200 == 0) {
            punisher.tickWave();
            sessions.clean();
            // /minecraft:reload komutlari bastan kurar
            commands.settle(false);
            duty.minute();
        }
        if (ticks % 20 == 0) {
            stats.add(health.tps(), vanish.visible(players.size()));
        }
        if (ticks % 100 == 0) {
            opWatch.check();
            // Disk isi oyunu bekletmesin
            log.background(() -> {
                state.save();
                if (ticks % 12_000 < 100) {
                    stats.save();
                }
            });
        }
        if (Sched.FOLIA) {
            health.spent(work.getAndSet(0));
            return;
        }
        long start = System.nanoTime();
        pinged.clear();
        for (PlayerData d : players.values()) {
            run(d);
            pinged.add(d.net);
        }
        Connection.tickAll(pinged);
        health.spent(System.nanoTime() - start);
    }

    private void run(PlayerData d) {
        try {
            int id = d.player.getEntityId();
            if (d.net.entityId != id) {
                entities.put(id, d.player);
                Connection.PLAYERS.add(id);
            }
            d.tick();
        } catch (RuntimeException | LinkageError e) {
            error(e);
        }
    }

    /** Beklenmeyen hatayi konsolu doldurmadan bildirir; kontroller calismaya devam eder. */
    public void error(Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastError > 10_000) {
            lastError = now;
            getLogger().log(Level.WARNING, "Beklenmeyen hata (bu ileti 10 saniyede en fazla bir kez yazılır)", t);
        }
    }

    public PlayerData data(Player p) {
        return players.get(p.getUniqueId());
    }

    public Collection<PlayerData> all() {
        return players.values();
    }

    /** Varlik numarasindan cevrimici oyuncu. */
    public Player byEntity(int id) {
        Player p = entities.get(id);
        return p != null && p.isOnline() ? p : null;
    }

    // ------------------------------------------------------------------ parcalar

    public Settings settings() {
        return settings;
    }

    public Checks checks() {
        return checks;
    }

    /** Butun duzeyler, ad sirasiyla: basit, orta, zor ve sunucu sahibinin ekledikleri. */
    public Map<String, Checks> levels() {
        return levels;
    }

    public Guide guide() {
        return guide;
    }

    public Punishments punishments() {
        return punishments;
    }

    public Messages messages() {
        return messages;
    }

    public Log log() {
        return log;
    }

    public Discord discord() {
        return discord;
    }

    public Health health() {
        return health;
    }

    public Violations violations() {
        return violations;
    }

    public Alerts alerts() {
        return alerts;
    }

    public Punisher punisher() {
        return punisher;
    }

    public Staff staff() {
        return staff;
    }

    public Watch watch() {
        return watch;
    }

    public Stats stats() {
        return stats;
    }

    public State state() {
        return state;
    }

    public Gate gate() {
        return gate;
    }

    public Countdown countdown() {
        return countdown;
    }

    public OpWatch opWatch() {
        return opWatch;
    }

    public Reports reports() {
        return reports;
    }

    /** kontrol.yml */
    public Rules rules() {
        return rules;
    }

    /** yasak.yml */
    public Limits limits() {
        return limits;
    }

    public Skin skin() {
        return skin;
    }

    public FightRules fightRules() {
        return fightRules;
    }

    /** Savas sistemi: {@code fights().in(uuid)} oyuncu savasta mi. */
    public Fights fights() {
        return fights;
    }

    public LimitRules limitRules() {
        return limitRules;
    }

    public Support support() {
        return support;
    }

    public TicketRules ticketRules() {
        return ticketRules;
    }

    public VpnRules vpnRules() {
        return vpnRules;
    }

    public Vpn vpn() {
        return vpn;
    }

    public BanRules banRules() {
        return banRules;
    }

    /** vanish.yml */
    public VanishRules vanishRules() {
        return vanishRules;
    }

    /** Susturulanlar. */
    public Mutes mutes() {
        return mutes;
    }

    /** sohbet.yml */
    public ChatRules chatRules() {
        return chatRules;
    }

    public ChatGuard chatGuard() {
        return chatGuard;
    }

    /** ceza-menusu.yml */
    public Penalties penalties() {
        return penalties;
    }

    /** Sohbet ayarini dosyaya yazar ve hemen uygular. @return basarili mi; degilse eskisi gecerli kalir */
    public synchronized boolean saveChat(String section, String key, String value) {
        Path f = new File(getDataFolder(), "sohbet.yml").toPath();
        try {
            // Dosya elle bozulduysa uzerine yazilmaz
            ChatRules.load(this);
            Files.write(f, YamlEditor.set(Files.readAllLines(f, StandardCharsets.UTF_8), section, key, value), StandardCharsets.UTF_8);
            chatRules = ChatRules.load(this);
        } catch (IOException | InvalidConfigurationException | RuntimeException e) {
            getLogger().warning("sohbet.yml yazılamadı, eski ayarlar geçerli: " + e.getMessage());
            return false;
        }
        return true;
    }

    /** Yetkili sohbeti. */
    public StaffChat staffChat() {
        return staffChat;
    }

    /** Yasaklar. */
    public Bans bans() {
        return bans;
    }

    /** Gizli yetkililer. */
    public Vanish vanish() {
        return vanish;
    }

    /** /ban, /vanish gibi ayara bagli komutlar. */
    public Commands commands() {
        return commands;
    }

    /** Hile kontrolleri (SS). */
    public Controls controls() {
        return controls;
    }

    public WorldEvents world() {
        return world;
    }
}
