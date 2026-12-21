package org.jestron.roseac.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Bir kontrol oyuncuyu isaretlediginde cagrilir. Iptal edilirse ihlal sayilmaz ve engelleme yapilmaz. */
public final class RoseFlagEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String check;
    private final double weight;
    private final double violations;
    private final String detail;
    private boolean cancelled;

    public RoseFlagEvent(Player player, String check, double weight, double violations, String detail) {
        super(player);
        this.check = check;
        this.weight = weight;
        this.violations = violations;
        this.detail = detail;
    }

    /** Kontrol anahtari, orn. Reach-A. */
    public String getCheck() {
        return check;
    }

    public double getWeight() {
        return weight;
    }

    /** Bu isaretle birlikte ulasilacak toplam ihlal seviyesi. */
    public double getViolations() {
        return violations;
    }

    public String getDetail() {
        return detail;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
