package net.camacraft.camafy.weather;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * The weather at one position, as {@link Weathers#at} found it: the background, every cell there
 * with its intensity, and what vanilla's weather code sees there. A snapshot: it doesn't change
 * after it is made.
 *
 * @param background    vanilla's global weather (what falls where no cell is)
 * @param cells         the cells covering the position, ascending priority, with their intensity there
 * @param rainLevel     the rain level vanilla sees here, 0 to 1 ({@code Level.getRainLevel})
 * @param thunderLevel  the thunder level vanilla sees here, already times the rain level ({@code Level.getThunderLevel})
 * @param skyDarkening  sky darkening in vanilla units (0 clear, 1 rain, 2 thunderstorm)
 * @param precipitation what falls here if it rains: {@code RAIN}, {@code SNOW} or {@code NONE}
 * @param exposed       whether the position is out under the sky ({@link Shelter})
 * @param wind          the wind here, m/s ({@link Wind#at})
 */
public record LocalWeather(VanillaWeather background, List<Sample> cells, float rainLevel, float thunderLevel,
                           float skyDarkening, Precipitation precipitation, boolean exposed, Vec3 wind) {

    /** A cell and its intensity at the position. */
    public record Sample(WeatherCell cell, float intensity) {}

    /** Whether it rains here in vanilla's sense ({@code isRaining}: rain level above 0.2), falling as anything. */
    public boolean isRaining() {
        return rainLevel > 0.2F;
    }

    /** Whether it thunders here ({@code isThundering}: thunder level above 0.9). */
    public boolean isThundering() {
        return thunderLevel > 0.9F;
    }

    /** Whether snow falls here (it rains, and what falls is snow). */
    public boolean isSnowing() {
        return isRaining() && precipitation == Precipitation.SNOW;
    }

    /** Whether rain lands on this very position ({@code isRainingAt}: raining, rain falls, out under the sky). */
    public boolean isRainingOn() {
        return isRaining() && precipitation == Precipitation.RAIN && exposed;
    }

    /** Whether snow lands on this very position. */
    public boolean isSnowingOn() {
        return isSnowing() && exposed;
    }

    /** The strongest intensity here of cells of {@code type}, 0 if none. */
    public float intensity(ResourceLocation type) {
        float best = 0;
        for (Sample s : cells) {
            if (s.cell.typeId().equals(type)) best = Math.max(best, s.intensity);
        }
        return best;
    }

    public boolean has(ResourceLocation type) {
        return intensity(type) > 0;
    }

    /** The cell that wins here: the highest priority, then the most intense. Null where no cell is. */
    public @Nullable Sample dominant() {
        Sample best = null;
        for (Sample s : cells) {
            if (best == null || s.cell.profile().priority() > best.cell.profile().priority()
                    || (s.cell.profile().priority() == best.cell.profile().priority() && s.intensity > best.intensity)) {
                best = s;
            }
        }
        return best;
    }
}
