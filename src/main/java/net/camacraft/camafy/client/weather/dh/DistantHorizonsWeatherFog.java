package net.camacraft.camafy.client.weather.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;

/**
 * Distant Horizons' LOD fog closes in with the weather's ({@code render.weatherFogWithDistantHorizons}). DH fogs
 * its LOD terrain by its own far-fog settings, as a share of its render radius, so under a weather that had closed
 * the view to 64 blocks the LOD hills beyond stood clear. Through DH's before-fog event (API 7, DH 2.3+) the frame's
 * LOD fog is set to start and end where the weather's does whenever a weather fog is in effect
 * ({@link net.camacraft.camafy.client.weather.WeatherFog}); DH's own settings hold otherwise. No DH type is named
 * here: {@link DistantHorizonsWeatherFogImpl} has them and is only loaded when DH with a new enough API is present.
 *
 * @since 0.1.41
 */
public final class DistantHorizonsWeatherFog {
    private DistantHorizonsWeatherFog() {}

    /** Client setup. */
    public static void init() {
        if (!ModPresence.isLoaded("distanthorizons")) return;
        try {
            if (!DistantHorizonsWeatherFogImpl.init()) {
                Camafy.LOGGER.info("[camafy] this Distant Horizons has no before-fog event (API 7 and up): weather fog is kept on vanilla's side only");
            }
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons weather fog stands down: {}", t.toString());
        }
    }
}
