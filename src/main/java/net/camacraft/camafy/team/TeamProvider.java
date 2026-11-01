package net.camacraft.camafy.team;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;

/**
 * A mod's teams, as {@link Teams} asks for them. Server thread only. Since 0.1.65.
 */
public interface TeamProvider {
    /** The team this provider puts {@code player} in right now, or null. Called often: keep it a lookup. */
    @Nullable
    Team teamOf(ServerPlayer player);

    /** The online players of one of this provider's teams (the player asking included when they belong). */
    Collection<ServerPlayer> onlineMembers(MinecraftServer server, Team team);

    /**
     * Whether this provider's answer stands for {@code player} even when it is no team, so {@link Teams#of(ServerPlayer)}
     * doesn't fall through to lower priorities: Game Start answers so for a player in a running free-for-all match, who
     * is on nobody's side there, not on their faction's. {@link Teams#of(ServerPlayer, TeamKind)} and
     * {@link Teams#all} still list every affiliation. Default: never. Since 0.1.65.
     */
    default boolean masks(ServerPlayer player) {
        return false;
    }
}
