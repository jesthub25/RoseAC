package org.jestron.roseac.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/** Iki oyuncu birbiriyle savasa girmeden hemen once bir kez cagrilir; iptal edilirse ikisi de girmez. */
public final class RoseCombatEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player victim;
    private boolean cancelled;

    public RoseCombatEvent(Player attacker, Player victim) {
        super(attacker);
        this.victim = victim;
    }

    /** Vurulan; vuran {@link #getPlayer()}. */
    public Player getVictim() {
        return victim;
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
