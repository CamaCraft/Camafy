package net.camacraft.camafy.client.season.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.season.Season;
import net.camacraft.camafy.season.SeasonState;
import net.camacraft.camafy.season.Seasons;
import net.minecraft.client.Minecraft;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

/**
 * Distant Horizons' LOD terrain takes the season's colours ({@code render.distantHorizonsLodsFollowTheSeason}).
 * Serene Seasons tints grass and foliage by replacing vanilla's biome colour resolvers, and DH's LOD colours go
 * through them, but DH works each block's tint out once per block state and biome and keeps it, and the LOD meshes
 * it built keep their colours until something rebuilds them: the LODs stayed in the season they were built in, and
 * the ones built in the first second of a join, before the server's season arrived, stayed in early spring. So on
 * the client, two seconds after the sub-season changes (the first one seen after a join counts), DH's block colour
 * caches are cleared and its render data dropped through its API, and it rebuilds every LOD section outward from
 * the player with today's colours (the way the Fabric mod "Serene Seasons X Distant Horizons" does it; its 1.20.1
 * Forge port's public source is an empty template). Only with Distant Horizons and Serene Seasons both present:
 * without Serene Seasons no colour changes with the season, and a rebuild of every LOD is not free. No network, no
 * server side: a client without DH, or a server, sees nothing of it. No DH type is named here:
 * {@link DistantHorizonsSeasonColorsImpl} has them and is only loaded when DH is present.
 *
 * @since 0.1.59
 */
public final class DistantHorizonsSeasonColors {
    /** Ticks between the sub-season's change on the client and the rebuild (the server's season and DH's level both settle). */
    private static final int DELAY_TICKS = 40;
    private static boolean ready;
    @Nullable
    private static Season.SubSeason last;
    private static int lastSerene = Integer.MIN_VALUE;
    private static long dueAt = -1L;
    /** Client ticks counted here: the level's game time stands still under /tick freeze (0.1.62). */
    private static long clientTicks;
    private static int refreshes;
    private static String lastResult = "none";

    private DistantHorizonsSeasonColors() {
    }

    /** Client setup. */
    public static void init(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("distanthorizons") || !ModPresence.isLoaded("sereneseasons")) return;
        try {
            DistantHorizonsSeasonColorsImpl.touch();
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons' LODs won't follow the season (its API isn't usable): {}", t.toString());
            return;
        }
        ready = true;
        forgeBus.addListener(DistantHorizonsSeasonColors::onClientTick);
        Camafy.LOGGER.info("[camafy] Distant Horizons' LODs follow Serene Seasons' colours (rebuilt after each sub-season change)");
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        clientTicks++;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            last = null;
            lastSerene = Integer.MIN_VALUE;
            dueAt = -1L;
            return;
        }
        if (!CamafyClientConfig.distantHorizonsLodsFollowTheSeason()) return;
        SeasonState state = Seasons.state(mc.level);
        Season.SubSeason now = state == null ? null : state.subSeason();
        // Camafy's season, and Serene Seasons' own client season: the vanilla chunks are coloured with the latter (it
        // re-renders them when it changes), so a change of either rebuilds the LODs (0.1.62)
        int serene = net.camacraft.camafy.client.season.ClientSeasons.sereneSubSeasonIndex();
        if ((now != null && now != last) || serene != lastSerene) {
            if (now != null) last = now;
            lastSerene = serene;
            dueAt = clientTicks + DELAY_TICKS;
        }
        if (dueAt >= 0L && clientTicks >= dueAt) {
            dueAt = -1L;
            refresh(now);
        }
    }

    /** Clears DH's colour caches and render data now (also the harness's and a command's way). */
    public static void refresh(@Nullable Season.SubSeason season) {
        if (!ready) return;
        try {
            lastResult = DistantHorizonsSeasonColorsImpl.refresh();
            refreshes++;
            Camafy.LOGGER.info("[camafy] Distant Horizons' LODs rebuilt for {}: {}", season == null ? "the season" : season, lastResult);
        } catch (RuntimeException | LinkageError e) {
            lastResult = "failed: " + e;
            Camafy.LOGGER.warn("[camafy] Distant Horizons' LOD rebuild for the season failed: {}", e.toString());
        }
    }

    /** Whether the module runs (DH and Serene Seasons present, DH's API usable). */
    public static boolean ready() {
        return ready;
    }

    /** How many rebuilds were asked of DH since the client started (for the harness). */
    public static int refreshes() {
        return refreshes;
    }

    /** What DH answered to the last rebuild (for the harness). */
    public static String lastResult() {
        return lastResult;
    }
}
