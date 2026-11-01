package net.camacraft.camafy.client.season.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.concurrent.atomic.LongAdder;

/**
 * Distant Horizons' LODs take every block's colour from the game's own block colours
 * ({@code render.distantHorizonsLodsTakeBlockColors}, mixin {@code client.distanthorizons.DhTintFastPathMixin}).
 * DH 3.3 works a tinted block's colour out once through {@code BlockColors} (vanilla's grass colour, Quark's Greener
 * Grass matrix wrapped round it, Serene Seasons' resolver inside), but keeps only the biome resolver's raw colour for
 * that block and biome, and every later LOD point of the pair takes that raw colour without asking {@code BlockColors}
 * again. So whatever a mod wraps round a block's colour (the main pack's Greener Grass: red and blue times 0.89, green
 * times 1.11, on grass, ferns and leaves) reached the vanilla chunks and not the LODs: the LOD land was a duller,
 * redder green than the grass in front of it in every season, a seam at the render distance (the owner, 2026-10-29:
 * "the serene seasons compat with distant horizons is also not working properly"; harness {@code seasons_dh} in the
 * main pack: grass green-to-red 1.62 near, 1.37 on the LODs). With this on, DH's shortcut is skipped and every LOD
 * point asks {@code BlockColors} as vanilla's chunks do; the resolver's colour itself stays cached by DH. No DH type is
 * named here.
 *
 * @since 0.1.63
 */
public final class DhLodBlockColors {
    private static volatile boolean on = true;
    private static final LongAdder THROUGH_BLOCK_COLORS = new LongAdder();

    private DhLodBlockColors() {
    }

    /** Client setup: follows the config switch, and rebuilds the LODs when it is flipped. */
    public static void init(IEventBus forgeBus) {
        if (!ModPresence.isLoaded("distanthorizons")) return;
        forgeBus.addListener(DhLodBlockColors::onClientTick);
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        boolean now = CamafyClientConfig.distantHorizonsLodsTakeBlockColors();
        if (now == on) return;
        on = now;
        try {
            Camafy.LOGGER.info("[camafy] Distant Horizons' LODs {} the game's block colours: {}", now ? "take" : "no longer take",
                    DistantHorizonsSeasonColorsImpl.refresh());
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons' LODs weren't rebuilt after the block colour switch: {}", e.toString());
        }
    }

    /** Whether DH's raw-colour shortcut is skipped (read by the mixin on DH's worker threads). */
    public static boolean on() {
        return on;
    }

    /** Called by the mixin each time it sends a LOD point through {@code BlockColors}. */
    public static void counted() {
        THROUGH_BLOCK_COLORS.increment();
    }

    /** LOD points sent through {@code BlockColors} since the client started (for the harness: proves the mixin applied). */
    public static long throughBlockColors() {
        return THROUGH_BLOCK_COLORS.sum();
    }
}
