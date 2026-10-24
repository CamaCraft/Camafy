package net.camacraft.camafy.minigame;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * A minigame host's rules, as other mods need to see them. Game Start registers one; mods that
 * hurt players or change blocks outside the normal damage/break events (Full Stop smashing blocks,
 * Nice Catch reeling a player, Grapple Unbound hooking one, Space Events cratering) and mods with their
 * own progression rules (JUDGE) ask {@link MatchPolicies} before acting.
 *
 * <p>Every method has a permissive default, so a host only overrides what it enforces.
 * Server thread only.
 */
public interface MatchPolicy {
    /** Whether {@code player} is currently in a match (JUDGE suspends its own rules while true). */
    default boolean inMatch(ServerPlayer player) {
        return false;
    }

    /** Whether {@code attacker} may harm or grab {@code victim} right now (pvp, grace, teams, safe regions). */
    default boolean canHarm(Entity attacker, Entity victim) {
        return true;
    }

    /** Whether the world at {@code pos} may be changed right now, optionally by {@code actor}. */
    default boolean mayAlter(ServerLevel level, BlockPos pos, @Nullable Entity actor) {
        return true;
    }

    /**
     * Why owned ships' rules ({@code ships.ShipAccess}) don't hold at this world position, or null when they do: a
     * zone where everything may be fought over (CamaCraft Frontiers' Warzone). The reason is shown to players.
     * Asked per block (a ship across a zone line is protected only on its protected side).
     * @since 0.1.44
     */
    @Nullable
    default Component shipsUnprotected(ServerLevel level, Vec3 worldPos) {
        return null;
    }
}
