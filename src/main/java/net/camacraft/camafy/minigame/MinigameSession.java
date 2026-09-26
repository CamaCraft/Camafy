package net.camacraft.camafy.minigame;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The host's view of one running match, handed to a {@link MinigameProvider}. Implemented by the
 * host, and valid from {@link MinigameProvider#begin} until {@link MinigameProvider#end}. Server
 * thread only.
 */
public interface MinigameSession {
    /**
     * Unique among live sessions and stable for this one (Game Start uses the game id). Providers
     * key their per-session state on it.
     */
    String id();

    /** The provider this session runs. Lets a modifier tell its own game from someone else's. */
    MinigameProvider minigame();

    MinecraftServer server();

    /** The level the match is played in, or null if the host doesn't tie matches to one. */
    ServerLevel level();

    /**
     * Participants in join order, online or not, spectators excluded. A live view: it shrinks as
     * players leave, so after a cancel it may be empty.
     */
    List<UUID> players();

    /** The participants who are online right now. */
    default List<ServerPlayer> onlinePlayers() {
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID id : players()) {
            ServerPlayer player = server().getPlayerList().getPlayer(id);
            if (player != null) out.add(player);
        }
        return out;
    }

    /**
     * A value staff configured for this game: the live value if something changed it mid-match,
     * else the game's default. Blank counts as unset. This is how a minigame reads its track, kart
     * parts or finish options without the host growing a field for every mod.
     *
     * @return the value, or null if unset
     */
    String var(String key);

    default String var(String key, String fallback) {
        String value = var(key);
        return value == null ? fallback : value;
    }

    /** Messages everyone in the match. {@code &} colour codes, as in host configs. */
    void broadcast(String message);

    /**
     * Reports that a player finished, at a 1-based place, the moment it happens. Optional: the
     * host learns the outcome from {@link MinigameProvider#result} regardless, and this only lets
     * it react straight away (an announcement, a script event).
     */
    void reportFinish(UUID player, int place);

    /**
     * Declares the match over now rather than at the host's next {@link MinigameProvider#result}
     * poll. The host ends its match with this result and then calls
     * {@link MinigameProvider#recordStats} and {@link MinigameProvider#end} as usual. Ignored
     * once the session has ended.
     */
    void reportOver(MinigameResult result);
}
