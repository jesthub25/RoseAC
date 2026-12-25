package org.jestron.roseac.vanish;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.raid.RaidTriggerEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.ProjectileSource;
import org.jestron.roseac.RoseAC;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Gizli yetkilinin iz birakmamasi. Yalnizca gizli biri varken kayitlidir. */
final class VanishListener implements Listener {

    /** Ozel mesaj komutlari. */
    static final Set<String> WHISPERS = new HashSet<>(Arrays.asList("msg", "tell", "w", "m", "t", "whisper", "pm", "dm", "mesaj", "ozelmesaj", "fisilda", "fısılda", "emsg", "etell", "epm", "ewhisper"));

    /** Sessiz bakista sandigin kopyasi; icinden esya alinmaz. */
    private static final class Look implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final RoseAC plugin;
    private final Vanish vanish;
    /** Son uyarilar; Folia'da her oyuncu baska is parcaciginda. */
    private final Map<String, Long> told = new ConcurrentHashMap<>();

    VanishListener(RoseAC plugin, Vanish vanish) {
        this.plugin = plugin;
        this.vanish = vanish;
    }

    private void stop(Entity who, Cancellable e) {
        if (who instanceof Player && vanish.is((Player) who)) {
            e.setCancelled(true);
        }
    }

    /** Engellenen isi soyler; basili tutulan tus sohbeti doldurmasin diye arada bir. */
    private void refuse(Player p, String key) {
        long now = System.currentTimeMillis();
        String id = p.getUniqueId() + key;
        Long last = told.get(id);
        if (last == null || now - last > 3000) {
            told.values().removeIf(t -> now - t > 3000);
            told.put(id, now);
            plugin.messages().send(p, key);
        }
    }

    /** Gizli yetkilinin dunyayi degistirmesi. */
    private void keep(Entity who, Cancellable e) {
        if (who instanceof Player && !vanish.rules().build && vanish.is((Player) who)) {
            e.setCancelled(true);
            refuse((Player) who, "vanish.blok-yasak");
        }
    }

    // ------------------------------------------------------------------ giris ve cikis

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        if (vanish.join(e.getPlayer())) {
            e.setJoinMessage(null);
        }
    }

    /** Karsilama eklentileri iletiyi sonradan yazar. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoined(PlayerJoinEvent e) {
        if (vanish.is(e.getPlayer())) {
            e.setJoinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoinedLast(PlayerJoinEvent e) {
        onJoined(e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        if (vanish.is(e.getPlayer())) {
            e.setQuitMessage(null);
        }
        vanish.quit(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuitLate(PlayerQuitEvent e) {
        if (vanish.is(e.getPlayer())) {
            e.setQuitMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuitLast(PlayerQuitEvent e) {
        onQuitLate(e);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPing(ServerListPingEvent e) {
        if (vanish.online().isEmpty()) {
            return;
        }
        try {
            for (Iterator<Player> i = e.iterator(); i.hasNext(); ) {
                if (vanish.is(i.next())) {
                    i.remove();
                }
            }
        } catch (UnsupportedOperationException | IllegalStateException ignored) {
            // Bu sunucu yazilimi listeyi degistirtmiyor
        }
        sample(e);
    }

    /** Paper'da ustune gelince cikan adlar ayri bir listede durur; 1.20.6'da yukaridaki silme oraya islemiyor. */
    private void sample(ServerListPingEvent e) {
        for (String list : new String[]{"getListedPlayers", "getPlayerSample"}) {
            try {
                Object all = Class.forName("com.destroystokyo.paper.event.server.PaperServerListPingEvent").getMethod(list).invoke(e);
                if (all instanceof List) {
                    ((List<?>) all).removeIf(x -> hiddenName(x));
                }
                return;
            } catch (NoSuchMethodException ignored) {
                // Eski Paper'da adi baska, Spigot'ta yok
            } catch (ReflectiveOperationException | RuntimeException x) {
                return;
            }
        }
    }

    private boolean hiddenName(Object listed) {
        for (String name : new String[]{"name", "getName"}) {
            try {
                Object n = listed.getClass().getMethod(name).invoke(listed);
                for (Player p : vanish.online()) {
                    if (p.getName().equals(n)) {
                        return true;
                    }
                }
                return false;
            } catch (ReflectiveOperationException ignored) {
                // Digeri denenir
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ yazisma

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        VanishRules r = vanish.rules();
        String label = Masking.label(e.getMessage());
        if (r.replies.contains(label) && vanish.lost(p)) {
            e.setCancelled(true);
            plugin.messages().send(p, "vanish.cevap-yok");
            return;
        }
        if (!r.nameCommands.contains(label)) {
            return;
        }
        String masked = Masking.mask(e.getMessage(), r.nameCommands, n -> {
            // Komutlar adin basini yazmayi da kabul eder
            Player t = Bukkit.getPlayerExact(n);
            t = t == null ? Bukkit.getPlayer(n) : t;
            return t != null && !vanish.sees(p, t);
        });
        if (masked != null) {
            e.setMessage(masked);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onComplete(TabCompleteEvent e) {
        if (!(e.getSender() instanceof Player)) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (Player v : vanish.online()) {
            if (!vanish.sees(e.getSender(), v)) {
                names.add(v.getName());
            }
        }
        if (!names.isEmpty() && e.getCompletions().stream().anyMatch(names::contains)) {
            List<String> left = new ArrayList<>(e.getCompletions());
            left.removeAll(names);
            e.setCompletions(left);
        }
    }

    /** Genel sohbete dalginlikla yazinca burada oldugu anlasilmasin. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        Player p = e.getPlayer();
        String mark = vanish.rules().chatMark, text = e.getMessage();
        if (mark.isEmpty() || !vanish.is(p) || plugin.controls().by(p) != null || plugin.staffChat().claims(p, text)) {
            return;
        }
        if (text.startsWith(mark) && text.length() > mark.length()) {
            e.setMessage(text.substring(mark.length()).trim());
        } else {
            e.setCancelled(true);
            plugin.messages().send(p, "vanish.sohbet", "isaret", mark);
        }
    }

    // ------------------------------------------------------------------ esya

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!vanish.rules().pickup) {
            stop(e.getEntity(), e);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onArrow(PlayerPickupArrowEvent e) {
        if (!vanish.rules().pickup) {
            stop(e.getPlayer(), e);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!vanish.rules().drop && vanish.is(e.getPlayer()) && !given()) {
            e.setCancelled(true);
            refuse(e.getPlayer(), "vanish.esya-atamazsin");
        }
    }

    /**
     * Eski surumlerde /give, eline gecsin diye bir an yere sahte esya atar. O engellenirse esya envantere bir kez daha
     * eklenir ve yetkiliye bosuna uyari gider. Gizliyken esya atmak seyrek oldugu icin cagri yigini okunabilir.
     */
    private static boolean given() {
        for (StackTraceElement s : new Throwable().getStackTrace()) {
            if (s.getClassName().endsWith("CommandGive") || s.getClassName().endsWith("GiveCommand")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ dunya

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) {
            return;
        }
        Player p = (Player) e.getEntity();
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && vanish.landing(p)) {
            e.setCancelled(true);
            return;
        }
        // Bosluk ve /kill isler
        String cause = e.getCause().name();
        if (!vanish.rules().damage && vanish.is(p) && !Arrays.asList("VOID", "KILL", "SUICIDE").contains(cause)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Entity by = e.getDamager();
        if (by instanceof Projectile && ((Projectile) by).getShooter() instanceof Entity) {
            by = (Entity) ((Projectile) by).getShooter();
        }
        if (!(by instanceof Player) || by.equals(e.getEntity()) || !vanish.is((Player) by)) {
            return;
        }
        Entity to = e.getEntity();
        if (to instanceof Player) {
            if (!vanish.rules().hit) {
                e.setCancelled(true);
                refuse((Player) by, "vanish.vuramazsin");
            }
        } else if (to instanceof LivingEntity && !(to instanceof ArmorStand)) {
            if (!vanish.rules().hitMobs) {
                e.setCancelled(true);
                refuse((Player) by, "vanish.canliya-vuramazsin");
            }
        } else {
            // Zirh askisi, cerceve, end kristali
            keep(by, e);
        }
    }

    /** Canavarlar ve deneyim kureleri pesine dusmesin. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        stop(e.getTarget(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHunger(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player && e.getFoodLevel() < ((Player) e.getEntity()).getFoodLevel()) {
            stop(e.getEntity(), e);
        }
    }

    /** Basinc plakasi, tuzak teli, ekili tarla. */
    @EventHandler(priority = EventPriority.LOW)
    public void onStep(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL) {
            stop(e.getPlayer(), e);
        }
    }

    // ------------------------------------------------------------------ blok

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        keep(e.getPlayer(), e);
    }

    /**
     * Kazmaya baslarken yalniz uyarilir: burada iptal edilirse sunucu sonunda duzeltme yollamaz, blok yetkilinin ekraninda
     * kirilmis kalabilir. Catlaklari zaten yalniz onu gorebilenler gorur.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDig(BlockDamageEvent e) {
        if (!vanish.rules().build && vanish.is(e.getPlayer())) {
            refuse(e.getPlayer(), "vanish.blok-yasak");
        }
    }

    /** Yatak ve kapi gibi cok bloklular da bu olaydan gecer. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onHang(HangingPlaceEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onUnhang(HangingBreakByEntityEvent e) {
        keep(e.getRemover(), e);
    }

    /** Zirh askisi, tekne, maden arabasi, end kristali. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        keep(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onVehicle(VehicleDamageEvent e) {
        keep(e.getAttacker(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBook(PlayerTakeLecternBookEvent e) {
        keep(e.getPlayer(), e);
    }

    /** Buz yuruyusu buyusu suyu dondurmasin. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFrost(EntityBlockFormEvent e) {
        if (!vanish.rules().build) {
            stop(e.getEntity(), e);
        }
    }

    // ------------------------------------------------------------------ etkilesim

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onMount(VehicleEnterEvent e) {
        touch(e.getEntered(), e);
    }

    private void touch(Entity who, Cancellable e) {
        if (who instanceof Player && !vanish.rules().touch && vanish.is((Player) who)) {
            e.setCancelled(true);
            refuse((Player) who, "vanish.etkilesim-yasak");
        }
    }

    /** Oyuncuya sag tik serbest: yetkili araclari ona baglidir. Diger eklentiler isini once gorsun diye en sonda. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof Player)) {
            touch(e.getPlayer(), e);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityAt(PlayerInteractAtEntityEvent e) {
        onEntity(e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onRaid(RaidTriggerEvent e) {
        stop(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBow(EntityShootBowEvent e) {
        shoot(e.getEntity(), e);
    }

    /** Kartopu, inci, iksir, olta, uc catal. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        ProjectileSource by = e.getEntity().getShooter();
        if (by instanceof Player) {
            shoot((Player) by, e);
        }
    }

    private void shoot(Entity who, Cancellable e) {
        if (who instanceof Player && !vanish.rules().shoot && vanish.is((Player) who)) {
            e.setCancelled(true);
            refuse((Player) who, "vanish.firlatamazsin");
        }
    }

    /** Diger eklentilerin blok araclari (secim baltasi gibi) isini once gorsun diye en sonda. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onUse(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getClickedBlock() == null || !vanish.is(p)) {
            return;
        }
        VanishRules r = vanish.rules();
        if (e.getAction() == Action.LEFT_CLICK_BLOCK) {
            // Nota blogu calmasin, ejderha yumurtasi kacmasin. Digerlerine dokunulmaz: bu izni kapatmak kirmayi da kapatir
            Material hit = e.getClickedBlock().getType();
            if (!r.touch && (hit == Material.NOTE_BLOCK || hit == Material.DRAGON_EGG)) {
                e.setUseInteractedBlock(Event.Result.DENY);
                refuse(p, r.build ? "vanish.etkilesim-yasak" : "vanish.blok-yasak");
            }
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || look(e) || e.useItemInHand() == Event.Result.DENY && e.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        Material m = e.getClickedBlock().getType(), item = e.getItem() == null ? Material.AIR : e.getItem().getType();
        boolean builds = Hands.builds(item);
        if (!r.build && builds) {
            e.setUseItemInHand(Event.Result.DENY);
            if (!Hands.window(m)) {
                refuse(p, "vanish.blok-yasak");
            }
        }
        if (Hands.window(m) && !(m == Material.LECTERN && builds) || !Hands.reacts(m)) {
            // Yasak esya yukarida durdu; tiklanan blok ya pencere acar ya da tepki vermez
            if (!r.build && builds && !Hands.window(m)) {
                e.setUseInteractedBlock(Event.Result.DENY);
            }
            return;
        }
        // Egilerek ve eli bosken kapi, dugme ve kol bilerek kullanilir
        boolean bare = p.isSneaking() && p.getInventory().getItemInMainHand().getType() == Material.AIR && p.getInventory().getItemInOffHand().getType() == Material.AIR;
        // Egilip esyayla tiklamak blogu degil esyayi kullanir
        if (!r.touch && !(bare && Hands.passage(m)) && !(r.build && p.isSneaking() && item != Material.AIR) && e.useInteractedBlock() != Event.Result.DENY) {
            e.setUseInteractedBlock(Event.Result.DENY);
            if (!builds || r.build) {
                refuse(p, "vanish.etkilesim-yasak");
            }
        }
    }

    /** Sandik kapagi ve sesi cevredekilere belli olmasin: icindekilerin kopyasi gosterilir. @return bu tik sandiga miydi */
    private boolean look(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (!vanish.rules().quietChests || p.isSneaking() || e.useInteractedBlock() == Event.Result.DENY) {
            return false;
        }
        Material m = e.getClickedBlock().getType();
        if (m == Material.ENDER_CHEST) {
            e.setCancelled(true);
            if (e.getHand() == EquipmentSlot.HAND) {
                p.openInventory(p.getEnderChest());
            }
            return true;
        }
        if (!Hands.loud(m)) {
            return false;
        }
        BlockState s = e.getClickedBlock().getState();
        if (!(s instanceof Container)) {
            return false;
        }
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) {
            return true;
        }
        Inventory from = ((Container) s).getInventory();
        Look look = new Look();
        look.inventory = Bukkit.createInventory(look, from.getSize(), plugin.messages().text("vanish.sandik"));
        for (int i = 0; i < from.getSize(); i++) {
            ItemStack x = from.getItem(i);
            look.inventory.setItem(i, x == null ? null : x.clone());
        }
        p.openInventory(look.inventory);
        plugin.messages().send(p, "vanish.sessiz-bakis");
        return true;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Look) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Look) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ durum degisimleri

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMode(PlayerGameModeChangeEvent e) {
        if (vanish.is(e.getPlayer())) {
            vanish.again(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        if (vanish.is(e.getPlayer())) {
            vanish.again(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        if (vanish.is(e.getPlayer())) {
            vanish.again(e.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        if (vanish.is(e.getEntity())) {
            e.setDeathMessage(null);
            if (!vanish.rules().drop) {
                // Yere esya sacilmaz, envanteri kalir
                e.setKeepInventory(true);
                e.setKeepLevel(true);
                e.getDrops().clear();
                e.setDroppedExp(0);
            }
        }
    }

    // ------------------------------------------------------------------ surume gore degisen olaylar

    /** Yalniz bazi sunucularda bulunan olaylar. */
    void optional() {
        hook("com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent", "getPlayer");
        // Sculk algilayicisi
        hook("org.bukkit.event.block.BlockReceiveGameEvent", "getEntity");
        silence();
    }

    private void hook(String event, String who) {
        try {
            Class<? extends Event> c = Class.forName(event).asSubclass(Event.class);
            Method m = c.getMethod(who);
            Bukkit.getPluginManager().registerEvent(c, this, EventPriority.LOW, (l, e) -> {
                if (!c.isInstance(e) || c.getName().contains("Experience") && vanish.rules().pickup) {
                    return;
                }
                try {
                    Object o = m.invoke(e);
                    if (o instanceof Player) {
                        stop((Player) o, (Cancellable) e);
                    }
                } catch (ReflectiveOperationException x) {
                    plugin.error(x);
                }
            }, plugin, true);
        } catch (ReflectiveOperationException | LinkageError ignored) {
            // Bu surumde yok
        }
    }

    /** Basarim duyurusu; Paper'da kapatilabilir. */
    private void silence() {
        for (Method m : PlayerAdvancementDoneEvent.class.getMethods()) {
            if (m.getName().equals("message") && m.getParameterCount() == 1) {
                Bukkit.getPluginManager().registerEvent(PlayerAdvancementDoneEvent.class, this, EventPriority.HIGHEST, (l, e) -> {
                    if (e instanceof PlayerAdvancementDoneEvent && vanish.is(((PlayerAdvancementDoneEvent) e).getPlayer())) {
                        try {
                            m.invoke(e, new Object[]{null});
                        } catch (ReflectiveOperationException x) {
                            plugin.error(x);
                        }
                    }
                }, plugin);
                return;
            }
        }
    }
}
