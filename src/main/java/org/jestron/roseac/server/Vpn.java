package org.jestron.roseac.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jestron.roseac.RoseAC;
import org.jestron.roseac.compat.Sched;
import org.jestron.roseac.config.VpnRules;
import org.jestron.roseac.config.VpnRules.Act;
import org.jestron.roseac.config.VpnRules.Mode;
import org.jestron.roseac.config.VpnRules.Spare;
import org.jestron.roseac.violation.Bans;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * VPN, proxy ve Tor adreslerinin denetimi. Karar bilinmiyorsa oyuncu iceri alinir: servis cokerse sunucu kapanmis gibi olmaz.
 * Cevaplar bellekte ve veritabaninda saklanir, ayni adres yeniden sorulmaz.
 */
public final class Vpn {

    public enum Kind {
        TEMIZ, VPN, TOR, VEKIL, VERI_MERKEZI;

        public String key() {
            return name().toLowerCase(Locale.ENGLISH).replace('_', '-');
        }
    }

    /** Bir adresin cevabi. */
    public static final class Verdict {
        /** IPv6'da adresin ilk yarisi: geri kalani ayni evde surekli degisir. */
        public final String address;
        public final Kind kind;
        public final String provider;
        public final String country;
        /** 0-100; servis vermediyse -1. */
        public final int risk;
        public final long time;

        public Verdict(String address, Kind kind, String provider, String country, int risk, long time) {
            this.address = address;
            this.kind = kind;
            this.provider = cut(provider, 100);
            this.country = cut(country, 8);
            this.risk = risk;
            this.time = time;
        }
    }

    /** Yakalanan giris. */
    public static final class Catch {
        public final long time;
        public final String name;
        public final String uuid;
        public final Kind kind;
        public final String provider;
        public final String country;
        public final boolean stopped;

        Catch(long time, String name, String uuid, Kind kind, String provider, String country, boolean stopped) {
            this.time = time;
            this.name = name;
            this.uuid = uuid;
            this.kind = kind;
            this.provider = provider;
            this.country = country;
            this.stopped = stopped;
        }

        private String line() {
            return time + "\t" + name + "\t" + uuid + "\t" + kind.name() + "\t" + provider.replace('\t', ' ') + "\t" + country + "\t" + stopped;
        }

        private static Catch of(String s) {
            String[] p = s.split("\t", -1);
            try {
                return p.length != 7 ? null : new Catch(Long.parseLong(p[0]), p[1], p[2], Kind.valueOf(p[3]), p[4], p[5], p[6].equals("true"));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** Servis soruyu geri cevirdi: hak bitti ya da anahtar yanlis. */
    private static final class Refused extends IOException {
        final long pause;

        Refused(String why, long pause) {
            super(why);
            this.pause = pause;
        }
    }

    public static final String PERMISSION = "roseac.vpn";
    private static final String EXEMPT = "roseac.vpn.muaf";
    private static final String CHECK = System.getProperty("roseac.proxycheck", "https://proxycheck.io");
    private static final String API = System.getProperty("roseac.ipapi", "http://ip-api.com");
    private static final String HUB = System.getProperty("roseac.iphub", "http://v2.api.iphub.info");
    private static final long DAY = 86_400_000L;
    private static final long QUIET = 600_000L;
    private static final int MEMORY = 20_000;
    private static final int CATCHES = 56;
    /** Ayni adresten bu kadar eski oyuncu giriyorsa orasi oyuncularin degil, sunucunun onundeki vekilin adresidir. */
    private static final int CROWD = 3;

    private final RoseAC plugin;
    private final Map<String, Verdict> known = Collections.synchronizedMap(new LinkedHashMap<String, Verdict>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Verdict> e) {
            return size() > MEMORY;
        }
    });
    private final Map<String, CompletableFuture<Verdict>> asking = new ConcurrentHashMap<>();
    /** Cevabi beklenmeden iceri alinanlar. */
    private final Map<UUID, CompletableFuture<Verdict>> late = Collections.synchronizedMap(new LinkedHashMap<UUID, CompletableFuture<Verdict>>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, CompletableFuture<Verdict>> e) {
            return size() > 500;
        }
    });
    private final Map<String, Set<String>> crowds = Collections.synchronizedMap(new LinkedHashMap<String, Set<String>>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Set<String>> e) {
            return size() > 5000;
        }
    });
    private final Map<String, Long> told = new LinkedHashMap<>();
    /** Yeniden eskiye. */
    private final Deque<Catch> catches = new ArrayDeque<>();
    /** Sunucunun onundeki vekil oldugu anlasilan adresler. */
    private final Set<String> shared = ConcurrentHashMap.newKeySet();
    private final Set<String> allowed = ConcurrentHashMap.newKeySet();
    private final Set<String> exempt = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor pool;
    private final AtomicInteger threads = new AtomicInteger();
    public final AtomicInteger asked = new AtomicInteger();
    public final AtomicInteger stopped = new AtomicInteger();
    public final AtomicInteger warned = new AtomicInteger();
    private volatile long mainUntil;
    private volatile long spareUntil;
    private volatile int fails;
    private volatile String problem = "";
    private volatile long lastNews;

    public Vpn(RoseAC plugin) {
        this.plugin = plugin;
        // Saldirida kuyruk dolarsa yenileri sorulmadan gecer; giris saldirisi bekcisi ayrica calisir
        this.pool = new ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(64), r -> {
            Thread t = new Thread(r, "RoseAC-vpn-" + threads.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        this.pool.allowCoreThreadTimeOut(true);
        State s = plugin.state();
        allowed.addAll(s.list("vpn.izinli"));
        exempt.addAll(s.list("vpn.muaf"));
        shared.addAll(s.list("vpn.vekil"));
        for (String line : s.list("vpn.yakalanan")) {
            Catch c = Catch.of(line);
            if (c != null) {
                catches.add(c);
            }
        }
        remember();
    }

    /** Onceki acilislarda sorulmus adresler. */
    public void remember() {
        plugin.log().addresses(System.currentTimeMillis() - plugin.vpnRules().keep, all -> all.forEach(v -> known.putIfAbsent(v.address, v)));
    }

    public void close() {
        pool.shutdownNow();
    }

    private static String cut(String s, int max) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}\u00a7]+", " ").trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    // ------------------------------------------------------------------ kapida

    /**
     * Giris is parcaciginda cagrilir, en cok ayardaki kadar bekler.
     *
     * @param trusted yetkili: sorulmaz
     * @return atilma ekrani; girebilirse null
     */
    public String check(UUID id, String name, String ip, boolean trusted) {
        VpnRules r = plugin.vpnRules();
        if (r.mode == Mode.KAPALI || Bans.local(ip)) {
            return null;
        }
        String address = address(ip);
        long first = Bukkit.getOfflinePlayer(id).getFirstPlayed(), age = first <= 0 ? 0 : System.currentTimeMillis() - first;
        if (age > DAY) {
            crowd(address, name);
        }
        if (trusted || r.veteran > 0 && age > r.veteran || free(id, name) || r.passes(ip) || shared.contains(address)) {
            return null;
        }
        Verdict v = cached(address);
        if (v == null) {
            CompletableFuture<Verdict> f = ask(ip, address);
            if (f == null) {
                return null;
            }
            try {
                v = f.get(r.wait, TimeUnit.SECONDS);
            } catch (TimeoutException e) {
                late.put(id, f);
                return null;
            } catch (ExecutionException e) {
                return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return v == null || infrastructure(address, v) ? null : judge(id, name, v);
    }

    /** Oyuncu iceride: izni hatirlanir, geciken cevap varsa simdi uygulanir. */
    public void joined(Player p) {
        String uuid = p.getUniqueId().toString();
        boolean may = p.hasPermission(EXEMPT);
        if (may ? exempt.add(uuid) : exempt.remove(uuid)) {
            plugin.state().set("vpn.muaf", new ArrayList<>(exempt));
        }
        CompletableFuture<Verdict> f = late.remove(p.getUniqueId());
        if (f == null || may) {
            return;
        }
        String name = p.getName();
        f.thenAccept(v -> {
            String text = v == null || plugin.vpnRules().mode == Mode.KAPALI ? null : judge(p.getUniqueId(), name, v);
            if (text != null && plugin.isEnabled()) {
                Sched.player(plugin, p, () -> p.kickPlayer(text));
            }
        });
    }

    private boolean free(UUID id, String name) {
        return allowed.contains(name.toLowerCase(Locale.ROOT)) || exempt.contains(id.toString());
    }

    /** Vekil arkasinda herkes ayni adresten gorunur; oyuncularin hepsi engellenmesin. */
    private void crowd(String address, String name) {
        Set<String> names = crowds.computeIfAbsent(address, k -> ConcurrentHashMap.newKeySet());
        names.add(name.toLowerCase(Locale.ROOT));
        Verdict v = cached(address);
        if (v != null) {
            infrastructure(address, v);
        }
    }

    private boolean infrastructure(String address, Verdict v) {
        Set<String> names = crowds.get(address);
        if (v.kind == Kind.TEMIZ || names == null || names.size() < CROWD) {
            return false;
        }
        if (shared.add(address)) {
            plugin.state().set("vpn.vekil", new ArrayList<>(shared));
            plugin.getLogger().warning("VPN engeli: eski oyuncuların birçoğu aynı veri merkezi adresinden giriyor. Bu adres sunucunun önündeki vekilin olmalı, artık denetlenmeyecek. "
                    + "Oyuncuların gerçek adresini görebilmek için vekilde (BungeeCord, Velocity, TCPShield...) IP iletmeyi aç.");
        }
        return true;
    }

    private Act act(Verdict v) {
        VpnRules r = plugin.vpnRules();
        Act a = v.kind == Kind.TEMIZ || r.trusts(v.provider) ? Act.GEC : v.kind == Kind.VEKIL ? r.proxy : v.kind == Kind.VERI_MERKEZI ? r.hosting : Act.ENGELLE;
        return a == Act.ENGELLE && r.mode == Mode.UYAR ? Act.UYAR : a;
    }

    /** @return atilma ekrani; girebilirse null */
    private String judge(UUID id, String name, Verdict v) {
        Act a = act(v);
        if (a == Act.GEC) {
            return null;
        }
        boolean stop = a == Act.ENGELLE;
        (stop ? stopped : warned).incrementAndGet();
        if (news(name + stop)) {
            Catch c = new Catch(System.currentTimeMillis(), name, id.toString(), v.kind, v.provider, v.country, stop);
            synchronized (catches) {
                catches.removeIf(o -> o.name.equalsIgnoreCase(name));
                catches.addFirst(c);
                while (catches.size() > CATCHES) {
                    catches.removeLast();
                }
                List<String> lines = new ArrayList<>();
                catches.forEach(o -> lines.add(o.line()));
                plugin.state().set("vpn.yakalanan", lines);
            }
            plugin.alerts().staff(plugin.messages().text(stop ? "vpn.engellendi" : "vpn.uyari", args(c)));
            plugin.discord().vpn(c);
        }
        return stop ? screen(v) : null;
    }

    private String screen(Verdict v) {
        String contact = plugin.vpnRules().contact;
        String text = plugin.messages().text("vpn.ekran", "tur", kind(v.kind));
        return contact.isEmpty() ? text : text + "\n" + plugin.messages().text("vpn.ekran-iletisim", "adres", contact);
    }

    public String kind(Kind k) {
        return plugin.messages().text("vpn.turler." + k.key());
    }

    public Object[] args(Catch c) {
        return new Object[]{"oyuncu", c.name, "tur", kind(c.kind), "saglayici", c.provider.isEmpty() ? "?" : c.provider, "ulke", c.country.isEmpty() ? "?" : c.country,
                "tarih", Bans.date(c.time), "sonuc", plugin.messages().text(c.stopped ? "vpn.sonuc-engel" : "vpn.sonuc-uyari")};
    }

    /** Durmadan yeniden deneyen oyuncu kanali doldurmasin. */
    private boolean news(String key) {
        long now = System.currentTimeMillis();
        synchronized (told) {
            told.values().removeIf(t -> now - t > QUIET);
            return told.putIfAbsent(key.toLowerCase(Locale.ROOT), now) == null;
        }
    }

    // ------------------------------------------------------------------ sorma

    /** IPv6'da /64: ayni evin adresleri. */
    static String address(String ip) {
        if (ip.indexOf(':') < 0) {
            return ip;
        }
        try {
            byte[] b = InetAddress.getByName(ip.replaceFirst("%.*$", "")).getAddress();
            if (b.length != 16) {
                return InetAddress.getByAddress(b).getHostAddress();
            }
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < 8; i += 2) {
                s.append(Integer.toHexString((b[i] & 0xFF) << 8 | b[i + 1] & 0xFF)).append(':');
            }
            return s.append(":/64").toString();
        } catch (UnknownHostException e) {
            return ip;
        }
    }

    private Verdict cached(String address) {
        Verdict v = known.get(address);
        return v == null || System.currentTimeMillis() - v.time > plugin.vpnRules().keep ? null : v;
    }

    /** Ayni adres icin tek soru; cevap yoksa sonuc null olur. @return su an sorulamiyorsa null */
    private CompletableFuture<Verdict> ask(String ip, String address) {
        long now = System.currentTimeMillis();
        if (now < mainUntil && (plugin.vpnRules().spare == Spare.YOK || now < spareUntil)) {
            return null;
        }
        try {
            return asking.computeIfAbsent(address, k -> CompletableFuture.supplyAsync(() -> {
                try {
                    return find(ip, address);
                } finally {
                    asking.remove(address);
                }
            }, pool));
        } catch (RejectedExecutionException e) {
            return null;
        }
    }

    /** Yetkilinin sorusu: onbellekte varsa hemen, yoksa servisten. Sonuc arka planda gelir; ogrenilemezse null. */
    public void look(String ip, Consumer<Verdict> result) {
        String address = address(ip);
        Verdict v = Bans.local(ip) ? new Verdict(address, Kind.TEMIZ, "Yerel ağ", "", -1, System.currentTimeMillis()) : cached(address);
        CompletableFuture<Verdict> f = v != null ? CompletableFuture.completedFuture(v) : ask(ip, address);
        if (f == null) {
            result.accept(null);
        } else {
            f.whenComplete((x, e) -> result.accept(x));
        }
    }

    private Verdict find(String ip, String address) {
        ip = ip.replaceFirst("%.*$", "");
        VpnRules r = plugin.vpnRules();
        Verdict v = null;
        long now = System.currentTimeMillis();
        if (now >= mainUntil) {
            asked.incrementAndGet();
            try {
                v = proxycheck(ip, address, get(CHECK + "/v2/" + ip + "?vpn=1&asn=1&risk=1&tag=0" + (r.key.isEmpty() ? "" : "&key=" + r.key), null, null));
                fails = 0;
                problem = "";
            } catch (Refused e) {
                mainUntil = now + e.pause;
                trouble("proxycheck.io: " + e.getMessage() + (r.key.isEmpty() ? " (vpn.yml'e ücretsiz anahtar yazarsan günlük hak 1000 olur)" : ""));
            } catch (IOException | RuntimeException e) {
                // Art arda ulasilamiyorsa her giris bosuna beklemesin
                if (++fails >= 3) {
                    mainUntil = now + 60_000L;
                }
                trouble("proxycheck.io cevap vermedi: " + e.getClass().getSimpleName());
            }
        }
        if (v == null && r.spare != Spare.YOK && now >= spareUntil) {
            boolean api = r.spare == Spare.IP_API;
            String name = api ? "ip-api.com" : "iphub.info";
            try {
                Map<String, String> head = new ConcurrentHashMap<>();
                v = api ? ipApi(address, get(API + "/json/" + ip + "?fields=status,message,countryCode,isp,as,proxy,hosting", null, head)) : ipHub(address, get(HUB + "/ip/" + ip, r.spareKey, head));
                if ("0".equals(head.get("x-rl"))) {
                    spareUntil = now + 60_000L;
                }
            } catch (Refused e) {
                spareUntil = now + (api ? 60_000L : e.pause);
                trouble(name + ": " + e.getMessage());
            } catch (IOException | RuntimeException e) {
                spareUntil = now + 30_000L;
                trouble(name + " cevap vermedi: " + e.getClass().getSimpleName());
            }
        }
        if (v != null) {
            known.put(address, v);
            plugin.log().address(v);
        }
        return v;
    }

    /** Ayni sorun konsola saatte bir yazilir. */
    private void trouble(String why) {
        long now = System.currentTimeMillis();
        boolean say = problem.isEmpty() || now - lastNews > 3_600_000L;
        problem = why;
        if (say) {
            lastNews = now;
            plugin.getLogger().warning("VPN engeli: " + why + ". Oyuncular şimdilik denetlenmeden giriyor.");
        }
    }

    private static JsonObject get(String url, String key, Map<String, String> head) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(5000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", "RoseAC");
        c.setRequestProperty("Accept", "application/json");
        if (key != null) {
            c.setRequestProperty("X-Key", key);
        }
        int code = c.getResponseCode();
        if (head != null && c.getHeaderField("X-Rl") != null) {
            head.put("x-rl", c.getHeaderField("X-Rl"));
        }
        String body;
        try (InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream()) {
            body = in == null ? "" : text(in);
        }
        JsonObject o = null;
        try {
            JsonElement e = new JsonParser().parse(body);
            o = e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (JsonParseException ignored) {
            // Asagida
        }
        if (code == 429) {
            throw new Refused("günlük hak bitti", 3_600_000L);
        }
        if (code == 401 || code == 403) {
            throw new Refused(o != null && !text(o, "message").isEmpty() ? cut(text(o, "message"), 120) : "anahtar kabul edilmedi", 3_600_000L);
        }
        if (o == null || code != 200) {
            throw new IOException("HTTP " + code);
        }
        return o;
    }

    private static String text(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] part = new byte[4096];
        int n;
        while ((n = in.read(part)) > 0) {
            b.write(part, 0, n);
            if (b.size() > 65_536) {
                throw new IOException("cevap çok uzun");
            }
        }
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    /** proxycheck.io v2 cevabi. */
    static Verdict proxycheck(String ip, String address, JsonObject o) throws IOException {
        String status = text(o, "status");
        if (status.equals("denied")) {
            throw new Refused("günlük hak bitti ya da anahtar kabul edilmedi", 3_600_000L);
        }
        JsonObject x = o.has(ip) && o.get(ip).isJsonObject() ? o.getAsJsonObject(ip) : null;
        if (x == null) {
            // IPv6 adresi baska yazimla donebilir
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                x = x == null && e.getValue().isJsonObject() ? e.getValue().getAsJsonObject() : x;
            }
        }
        if (x == null || text(x, "proxy").isEmpty()) {
            throw new IOException("beklenmeyen cevap: " + status);
        }
        String type = text(x, "type").toUpperCase(Locale.ENGLISH), provider = text(x, "provider");
        if (x.has("operator") && x.get("operator").isJsonObject() && !text(x.getAsJsonObject("operator"), "name").isEmpty()) {
            provider = text(x.getAsJsonObject("operator"), "name");
        }
        boolean yes = text(x, "proxy").equalsIgnoreCase("yes");
        Kind k = yes ? type.equals("VPN") ? Kind.VPN : type.equals("TOR") ? Kind.TOR : Kind.VEKIL : type.equals("HOSTING") ? Kind.VERI_MERKEZI : Kind.TEMIZ;
        int risk = -1;
        try {
            risk = (int) Double.parseDouble(text(x, "risk"));
        } catch (NumberFormatException ignored) {
            // Verilmemis
        }
        return new Verdict(address, k, (provider + " " + text(x, "asn")).trim(), text(x, "isocode"), risk, System.currentTimeMillis());
    }

    static Verdict ipApi(String address, JsonObject o) throws IOException {
        if (!text(o, "status").equals("success")) {
            throw new IOException("beklenmeyen cevap: " + text(o, "message"));
        }
        Kind k = text(o, "proxy").equals("true") ? Kind.VPN : text(o, "hosting").equals("true") ? Kind.VERI_MERKEZI : Kind.TEMIZ;
        String as = text(o, "as");
        return new Verdict(address, k, (text(o, "isp") + " " + (as.isEmpty() ? "" : as.split(" ")[0])).trim(), text(o, "countryCode"), -1, System.currentTimeMillis());
    }

    /** block: 0 ev, 1 ev disi (barindirma, proxy, VPN), 2 ikisi birden olabilir. */
    static Verdict ipHub(String address, JsonObject o) throws IOException {
        String block = text(o, "block");
        if (!block.matches("[012]")) {
            throw new IOException("beklenmeyen cevap");
        }
        return new Verdict(address, block.equals("1") ? Kind.VPN : block.equals("2") ? Kind.VERI_MERKEZI : Kind.TEMIZ, (text(o, "isp") + (text(o, "asn").isEmpty() ? "" : " AS" + text(o, "asn"))).trim(),
                text(o, "countryCode"), -1, System.currentTimeMillis());
    }

    // ------------------------------------------------------------------ yonetim

    /** @return degisti mi */
    public boolean allow(String name, boolean on) {
        String key = name.toLowerCase(Locale.ROOT);
        if (on ? !allowed.add(key) : !allowed.remove(key)) {
            return false;
        }
        List<String> all = new ArrayList<>(allowed);
        Collections.sort(all);
        plugin.state().set("vpn.izinli", all);
        return true;
    }

    public boolean allowed(String name) {
        return allowed.contains(name.toLowerCase(Locale.ROOT));
    }

    public List<String> allowed() {
        List<String> all = new ArrayList<>(allowed);
        Collections.sort(all);
        return all;
    }

    /** Yakalananlar, yeniden eskiye. */
    public List<Catch> catches() {
        synchronized (catches) {
            return new ArrayList<>(catches);
        }
    }

    /** Oyuncunun son yakalanisi; yoksa null. */
    public Catch of(String name) {
        for (Catch c : catches()) {
            if (c.name.equalsIgnoreCase(name)) {
                return c;
            }
        }
        return null;
    }

    public int size() {
        return known.size();
    }

    /** Servisin su anki sorunu; yoksa bos. */
    public String problem() {
        return problem;
    }

    /** Anahtar degismis olabilir: durdurulmus sorular yeniden denenir. */
    public void retry() {
        mainUntil = 0;
        spareUntil = 0;
        fails = 0;
        problem = "";
    }

    /** Hatirlanan cevaplari unutur. */
    public void forget() {
        known.clear();
        crowds.clear();
        shared.clear();
        plugin.state().set("vpn.vekil", null);
        plugin.log().forgetAddresses();
        retry();
    }
}
