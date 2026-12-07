package net.camacraft.camafy.client.weather.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import org.jetbrains.annotations.Nullable;

/**
 * Distant Horizons' LOD fog closes in with the weather's ({@code render.weatherFogWithDistantHorizons}). DH fogs
 * its LOD terrain by its own far-fog settings, as a share of its LOD render distance, so under a weather that had
 * closed the view to 64 blocks the LOD hills beyond stood clear. Through DH's before-fog event (API 7, DH 2.3+) the
 * frame's LOD fog is blended from DH's own toward the weather's by how far the weather is into its pull
 * ({@link net.camacraft.camafy.client.weather.WeatherFog#blend}): 0.1.41 set the weather's fog outright, which
 * fogged every LOD out at the render distance the moment a cell was entered (the owner: "distant horizons chunks
 * vanish ... and the fog snaps into place"); DH's own settings hold outside weather. No DH type is named here:
 * {@link DistantHorizonsWeatherFogImpl} has them and is only loaded when DH with a new enough API is present.
 *
 * @since 0.1.41
 */
public final class DistantHorizonsWeatherFog {
    private static volatile boolean ready;

    private DistantHorizonsWeatherFog() {}

    /** Client setup. */
    public static void init() {
        if (!ModPresence.isLoaded("distanthorizons")) return;
        try {
            if (!DistantHorizonsWeatherFogImpl.init()) {
                Camafy.LOGGER.info("[camafy] this Distant Horizons has no before-fog event (API 7 and up): weather fog is kept on vanilla's side only");
            } else {
                ready = true;
                DhWeatherFogTerrain.init(); // patch dh_weather_fog_terrain (0.1.143)
            }
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons weather fog stands down: {}", t.toString());
        }
    }

    /**
     * DH's own far fog, as it would draw it this frame without any weather: {start, end} in blocks, then its minimum
     * and maximum thickness and the LOD render distance it is a share of. Null without DH (or before it has drawn).
     *
     * @since 0.1.42
     */
    public static float @Nullable [] ownFog() {
        if (!ready) return null;
        try {
            return DistantHorizonsWeatherFogImpl.ownFog();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** For the harness: the fog last handed to DH ("own", or "start-end w=weight" in blocks). */
    public static String describe() {
        return ready ? DistantHorizonsWeatherFogImpl.describe() : "no-dh";
    }
}
