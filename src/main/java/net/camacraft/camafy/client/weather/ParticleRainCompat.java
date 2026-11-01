package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

/**
 * Particle weather mods (Particle Rain 4.x in the main pack, Pretty Rain in uhhh clean) draw rain drops or snow flakes
 * where the biome says ({@code Biome.getPrecipitationAt}, which Serene Seasons makes seasonal on the client), not where
 * Camafy's local weather says: under a cell that forces its kind through a snow line (an ice storm's freezing rain at
 * 0.0, acid rain in a desert) they drew the other kind beside Camafy's own sheet and splashes (harness
 * {@code mw_season_fall}, 2026-10-30: snow flakes and rain splashes together under a winter ice storm). Their question
 * is answered here with what falls at the position by Camafy ({@code WeatherHooks.precipitationAt}: the deciding cell's
 * rule through its snow line, else the season's), only while the level has local weather; elsewhere they ask the biome
 * as before. Mixins {@code mixin.client.weather.ParticleRainPrecipitationMixin} and {@code PrettyRainPrecipitationMixin},
 * applied only with those mods' classes; {@code -Dcamafy.particleRainFollowsLocalWeather=false} leaves them out.
 *
 * @since 0.1.64
 */
public final class ParticleRainCompat {
    private ParticleRainCompat() {
    }

    /** What falls at {@code pos} by Camafy's local weather, as vanilla's enum, or null where the level has none (ask the biome). */
    public static @Nullable Biome.Precipitation precipitationAt(Level level, BlockPos pos) {
        if (level == null) return null;
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return null;
        return WeatherHooks.precipitationAt(level, pos.immutable()).toVanilla();
    }
}
