package net.camacraft.camafy.client.season;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.sereneseasons.SereneSeasons;
import net.camacraft.camafy.season.SeasonState;
import net.camacraft.camafy.season.Seasons;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * The client's season ({@code camafy:seasons}): the server's last word for the world the player is in. Until 0.1.62 it was
 * run forward by the client's game time between syncs (one tick a tick), which with VS Genesis' clock (about a third of a
 * day-time tick a tick) ran ahead of the server's season and could step over a sub-season's edge and back; the server
 * sends it at least every second while it moves, so its last word is as near as the client needs.
 *
 * <p>With Serene Seasons the same season is set on Serene Seasons' own client counter every client tick
 * ({@link #sereneCounterBeforeItsStep}, mixin {@code client.sereneseasons.SeasonHandlerClientClockMixin}): the colours the
 * vanilla chunks are meshed with and the ones Distant Horizons' LODs are rebuilt with then come from one season.
 *
 * @since 0.1.59
 */
public final class ClientSeasons {
    @Nullable
    private static ResourceKey<Level> dimension;
    private static long yearTicks, position;
    private static boolean advancing;
    @Nullable
    private static Map<Object, Integer> sereneCounters;
    private static boolean sereneLooked;

    private ClientSeasons() {
    }

    public static void init() {
        Seasons.setClientSource(ClientSeasons::state);
    }

    public static void handle(ResourceKey<Level> dim, long year, long pos, boolean moving) {
        dimension = dim;
        yearTicks = year;
        position = pos;
        advancing = moving;
    }

    @Nullable
    static SeasonState state(Level level) {
        if (yearTicks <= 0L || dimension == null || !dimension.equals(level.dimension())) return null;
        return new SeasonState(yearTicks, Math.floorMod(position, yearTicks));
    }

    /** Whether the server says the season moves (its day time runs). */
    public static boolean advancing() {
        return advancing;
    }

    /**
     * Serene Seasons' client step adds one to its counter for the player's dimension: set it to one short of the server's
     * season first, so the step lands on it. Only where the server told this client a season whose year is Serene Seasons'
     * cycle (a server running Camafy's clock with Serene Seasons in that world); otherwise Serene Seasons counts as it does.
     */
    @SuppressWarnings("unchecked")
    public static void sereneCounterBeforeItsStep() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || yearTicks <= 0L || dimension == null || !dimension.equals(mc.level.dimension())) return;
        int cycle = SereneSeasons.cycleDuration();
        if (cycle <= 0 || cycle != yearTicks) return;
        Map<Object, Integer> counters = sereneCounters();
        if (counters == null) return;
        // Serene Seasons' own client step sees the sub-season it lands on and re-renders the world for its colours itself
        // (harness seasons_tint, 2026-11-09: a field recoloured as one after a six-sub-season jump, with no re-render from here)
        counters.put(dimension, (int) Math.floorMod(position - 1L, (long) cycle));
    }

    /** Serene Seasons' client sub-season (0 early spring ... 11 late winter) for the player's dimension, or -1. */
    public static int sereneSubSeasonIndex() {
        Minecraft mc = Minecraft.getInstance();
        Map<Object, Integer> counters = sereneCounters();
        int cycle = SereneSeasons.cycleDuration();
        if (mc.level == null || counters == null || cycle < 12) return -1;
        Integer ticks = counters.get(mc.level.dimension());
        return ticks == null ? -1 : (int) Math.min(11L, Math.floorMod((long) ticks, (long) cycle) * 12L / cycle);
    }

    /** Serene Seasons' client counters by dimension ({@code SeasonHandlerClient.clientSeasonCycleTicks}, live), or null without the mod. */
    @Nullable
    @SuppressWarnings("unchecked")
    public static Map<Object, Integer> sereneCounters() {
        if (!sereneLooked) {
            sereneLooked = true;
            if (SereneSeasons.available()) {
                try {
                    Field f = Class.forName("sereneseasons.season.SeasonHandlerClient").getField("clientSeasonCycleTicks");
                    sereneCounters = (Map<Object, Integer>) f.get(null);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    Camafy.LOGGER.warn("[camafy] Serene Seasons' client season counter couldn't be reached ({}); it counts on its own", e.toString());
                }
            }
        }
        return sereneCounters;
    }
}
