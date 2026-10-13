package net.camacraft.camafy.weather.impl;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.camacraft.camafy.data.PlayerSessions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Sends each player the cells near them: new and changed cells when they change, cells coming into
 * range once a second, removals when a cell ends or leaves range. Between updates the client moves
 * and fades cells itself (the same {@link CellBase#step}), and moving cells are resent every
 * few seconds so the two never drift apart.
 *
 * <p>"Near" is the server's view distance plus a margin, measured to the cell's edge, with some
 * hysteresis so a cell at the boundary isn't sent and dropped over and over; for a cell that darkens
 * the sky, at least {@code weather.cloudShadeSyncRange} (its clouds are drawn dark from afar).
 */
public final class WeatherSync {
    private static final double MARGIN = 64.0, HYSTERESIS = 48.0;
    private static final int RANGE_CHECK = 20;

    static final class View {
        @Nullable ResourceKey<Level> dimension;
        final Long2IntOpenHashMap known = new Long2IntOpenHashMap();
        boolean frozen;
        boolean reset = true;
    }

    private static final PlayerSessions<View> VIEWS = PlayerSessions.create(id -> new View());

    private WeatherSync() {}

    /** The player's client gets everything again on the next tick (login, respawn, dimension change). */
    public static void requestReset(ServerPlayer player) {
        VIEWS.get(player).reset = true;
    }

    static void tick(ServerLevel level, LevelWeather lw, boolean changed) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;
        double range = (level.getServer().getPlayerList().getViewDistance() + 1) * 16.0 + MARGIN;
        double cloudRange = Math.max(range, net.camacraft.camafy.CamafyConfig.weatherCloudSyncRange());
        long time = level.getGameTime();
        for (ServerPlayer player : players) {
            if (!WeatherNetwork.CHANNEL.hasChannel(player)) continue;
            View view = VIEWS.get(player);
            boolean reset = view.reset || view.dimension != level.dimension();
            if (!reset && !changed && view.frozen == lw.frozen && (time + player.getId()) % RANGE_CHECK != 0) continue;
            CellSyncPacket packet = diff(level, lw, player, view, reset, range, cloudRange);
            if (packet != null) WeatherNetwork.CHANNEL.toPlayer(player, packet);
        }
    }

    private static @Nullable CellSyncPacket diff(ServerLevel level, LevelWeather lw, ServerPlayer player, View view, boolean reset,
                                                 double viewRange, double cloudRange) {
        if (reset) {
            view.known.clear();
            view.dimension = level.dimension();
            view.reset = false;
        }
        List<CellState> upserts = null;
        LongArrayList removals = null;
        double px = player.getX(), pz = player.getZ();
        for (CellImpl c : lw.cells) {
            double range = c.profile().skyDarkening() > 0.0F ? cloudRange : viewRange;
            double outside = -c.insideBy(px, pz);
            boolean known = view.known.containsKey(c.id);
            boolean near = outside <= range || (known && outside <= range + HYSTERESIS);
            if (near) {
                if (!known || view.known.get(c.id) != c.revision) {
                    if (upserts == null) upserts = new ArrayList<>();
                    upserts.add(CellState.of(c));
                    view.known.put(c.id, c.revision);
                }
            } else if (known) {
                if (removals == null) removals = new LongArrayList();
                removals.add(c.id);
                view.known.remove(c.id);
            }
        }
        if (!view.known.isEmpty() && view.known.size() > countKnownLive(lw, view)) {
            for (LongIterator it = view.known.keySet().iterator(); it.hasNext(); ) {
                long id = it.nextLong();
                if (!lw.byId.containsKey(id)) {
                    if (removals == null) removals = new LongArrayList();
                    removals.add(id);
                    it.remove();
                }
            }
        }
        boolean frozenChanged = view.frozen != lw.frozen;
        view.frozen = lw.frozen;
        if (!reset && upserts == null && removals == null && !frozenChanged) return null;
        return new CellSyncPacket(level.dimension().location(), reset, lw.frozen,
                upserts == null ? List.of() : upserts, removals == null ? new long[0] : removals.toLongArray());
    }

    private static int countKnownLive(LevelWeather lw, View view) {
        int n = 0;
        for (CellImpl c : lw.cells) {
            if (view.known.containsKey(c.id)) n++;
        }
        return n;
    }
}
