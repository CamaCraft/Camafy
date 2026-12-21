package net.camacraft.camafy.combat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Posted on Forge's bus when the body a player left by logging out in combat was killed (since 0.1.157): the player is
 * dead and comes back dead. Their own death event comes only when they return (with {@link CombatBodies#COMBAT_LOGOUT}
 * as its source and no attacker), so a mod that counts kills between players (a kill streak) hears the kill here.
 * Not cancelable.
 */
public class CombatBodyKilledEvent extends Event {
    private final UUID owner;
    private final String ownerName;
    @Nullable
    private final ServerPlayer killer;

    public CombatBodyKilledEvent(UUID owner, String ownerName, @Nullable ServerPlayer killer) {
        this.owner = owner;
        this.ownerName = ownerName;
        this.killer = killer;
    }

    /** The player whose body it was. */
    public UUID getOwner() {
        return owner;
    }

    public String getOwnerName() {
        return ownerName;
    }

    /** The player who killed it; null for anything else (a mob, a hazard, {@code /kill}). */
    @Nullable
    public ServerPlayer getKiller() {
        return killer;
    }
}
