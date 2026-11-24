package net.camacraft.camafy.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where local weather happens (0.1.115). A dimension gets weather cells, and a weather mod's base wind, when its
 * dimension type is natural, has sky light and has no ceiling: the overworld and its kind (Multiworld's and Fantasy's
 * copies, VS Genesis planets made from them), the Aether, the Twilight Forest, Ad Astra's and Genesis' planets. A type
 * that is not natural gets none whatever its sky: DimDoors' Limbo and its pocket dimensions have a sky and no ceiling,
 * so until 0.1.115 wind and weather ran through them. The Nether and the End have no sky light or a ceiling, as before.
 *
 * <p>{@code weather.naturalDimensionsOnly} (camafy-common.toml, on) is the natural part of the rule; {@code weather.alsoIn}
 * names dimensions in whatever their type and {@code weather.neverIn} names them out, in {@link Dimensions#matches}'
 * grammar. The choice for a dimension is logged once on the server when it is first asked. This is a rule of the
 * framework, read by {@link SpawnRules#weatherDimension} (every type's default) and {@link Weathers#localWeatherAllowed};
 * a type that sets its own {@link SpawnRules.Builder#dimensions} predicate decides for itself.
 */
public final class WeatherDimensions {
    private static final Set<ResourceKey<Level>> LOGGED = ConcurrentHashMap.newKeySet();

    private WeatherDimensions() {}

    /** Whether local weather happens in the level (see the class note). */
    public static boolean allowed(Level level) {
        DimensionType type = level.dimensionType();
        boolean on;
        String why;
        if (Dimensions.matches(level, CamafyConfig.weatherNeverIn())) {
            on = false;
            why = "named in weather.neverIn";
        } else if (Dimensions.matches(level, CamafyConfig.weatherAlsoIn())) {
            on = true;
            why = "named in weather.alsoIn";
        } else if (!type.hasSkyLight()) {
            on = false;
            why = "no sky light";
        } else if (type.hasCeiling()) {
            on = false;
            why = "a ceiling";
        } else if (CamafyConfig.weatherNaturalDimensionsOnly() && !type.natural()) {
            on = false;
            why = "a sky, but the dimension type is not natural (a pocket world); weather.alsoIn names it in";
        } else {
            on = true;
            why = type.natural() ? "a natural sky without a ceiling" : "sky light and no ceiling (weather.naturalDimensionsOnly is off)";
        }
        if (level instanceof ServerLevel && LOGGED.add(level.dimension())) {
            Camafy.LOGGER.info("Weather: local weather {} in {} (dimension type {}: {})", on ? "on" : "off",
                    level.dimension().location(), level.dimensionTypeId().location(), why);
        }
        return on;
    }

    /** Forgets which dimensions were logged, so the next server in this game logs them again. */
    public static void forget() {
        LOGGED.clear();
    }
}
