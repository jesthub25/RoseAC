package org.jestron.roseac.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Ceza uygulanmadan hemen once cagrilir; iptal edilebilir. */
public final class RosePunishEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String check;
    private final String punishment;
    private boolean cancelled;

    public RosePunishEvent(Player player, String check, String punishment) {
        super(player);
        this.check = check;
        this.punishment = punishment;
    }

    public String getCheck() {
        return check;
    }

    /** cezalar.yml icindeki ad, orn. kick. */
    public String getPunishment() {
        return punishment;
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
