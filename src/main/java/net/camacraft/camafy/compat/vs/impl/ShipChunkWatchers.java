package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;

/**
 * A dimension's chunks go only to players in that dimension ({@code valkyrienSkies.shipChunksStayInTheirDimension}).
 *
 * <p>Valkyrien Skies 2.4.11 adds the players it has watching a ship's chunk to every chunk map's answer for that
 * chunk ({@code MixinChunkMap.postGetPlayersWatchingChunk}), from a table that keys ship chunks by their position
 * alone, never by dimension (core's chunk tracker ignores the dimension it is asked for). A ship moved to another
 * dimension keeps its shipyard chunk positions (VS Genesis carrying a ship and its crew to space: VS copies the chunks
 * into the new dimension, loading them there, before the players follow), so the new dimension's chunk map sent the
 * ship's chunks to the players still in the old one. Their client read a chunk of another dimension into its level: in
 * the owner's freeze (2026-10-11) "Error executing task on Client ... readerIndex(2234) + length(1) exceeds
 * writerIndex(2234)" (the space dimension's chunks have fewer sections than the overworld's), with dimensions of one
 * height another world's blocks put where they don't belong. Vanilla never sends a chunk across dimensions; this
 * drops the players of other levels from the answer, after VS's handler.
 *
 * <p>Server thread (chunk maps). {@code -Dcamafy.shipChunksStayInDimension=false} turns it off for a run.
 *
 * @since 0.1.37
 */
public final class ShipChunkWatchers {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipChunksStayInDimension"));
    private static volatile long loggedAt;
    private static volatile int dropped;

    private ShipChunkWatchers() {}

    /**
     * {@code players} without those in other levels than {@code level}, or null when there is nothing to drop (the
     * common case: no list is copied).
     */
    public static List<ServerPlayer> ofLevel(ServerLevel level, ChunkPos pos, List<ServerPlayer> players) {
        if (players == null || players.isEmpty() || FORCED_OFF || !CamafyConfig.shipChunksStayInTheirDimension()) return null;
        int n = players.size();
        for (int i = 0; i < n; i++) {
            ServerPlayer p = players.get(i);
            if (p.level() == level) continue;
            List<ServerPlayer> kept = new ArrayList<>(n - 1);
            for (ServerPlayer q : players) if (q.level() == level) kept.add(q);
            dropped++;
            long now = System.nanoTime();
            if (loggedAt == 0L || now - loggedAt > 60_000_000_000L) {
                loggedAt = now;
                Camafy.LOGGER.info("[Camafy] chunk {} of {} was about to be sent to {} in {} (Valkyrien Skies' ship chunk watchers): "
                                + "left out (valkyrienSkies.shipChunksStayInTheirDimension; logged once a minute)",
                        pos, level.dimension().location(), p.getGameProfile().getName(), p.level().dimension().location());
            }
            return kept;
        }
        return null;
    }

    /**
     * Whether sending {@code chunk} of {@code level} to {@code player} would send it into another dimension: the player
     * was picked before it changed dimension (C2ME's deferred chunk sends, Valkyrien Skies' watch tasks waiting for the
     * chunk to tick) or by a path that never asked the chunk map. Such a send is dropped (true).
     */
    public static boolean sendsAcross(ServerLevel level, net.minecraft.world.level.chunk.LevelChunk chunk, ServerPlayer player) {
        if (player.level() == level || FORCED_OFF || !CamafyConfig.shipChunksStayInTheirDimension()) return false;
        dropped++;
        long now = System.nanoTime();
        if (loggedAt == 0L || now - loggedAt > 60_000_000_000L) {
            loggedAt = now;
            Camafy.LOGGER.info("[Camafy] chunk {} of {} was about to be sent to {} in {}: left out "
                            + "(valkyrienSkies.shipChunksStayInTheirDimension; logged once a minute)",
                    chunk.getPos(), level.dimension().location(), player.getGameProfile().getName(), player.level().dimension().location());
        }
        return true;
    }

    /** How many answers had players of other dimensions taken out (for the harness). */
    public static int dropped() {
        return dropped;
    }
}
