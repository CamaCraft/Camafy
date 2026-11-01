package net.camacraft.camafy.season;

import net.camacraft.camafy.compat.sereneseasons.SereneSeasons;
import net.camacraft.camafy.season.impl.SeasonClock;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

import javax.annotation.Nullable;

/**
 * Seasons for every mod in the pack: one clock ({@link #state}), and what the season does to a biome
 * ({@link #temperature}, {@link #precipitation}).
 *
 * <p><b>The clock.</b> A year runs on the world's <i>running</i> day time ({@code level.getLevelData().getDayTime()}),
 * so {@code /time add} and a night slept move the season as they move the day, and nothing moves while
 * {@code doDaylightCycle} is off or the game is frozen. With VS Genesis that is Genesis' own clock: Genesis turns
 * {@code Level.getDayTime()} into the sun's time of day, which wraps every day, so a season counted from its changes
 * (Serene Seasons' own clock, More Weathers' first one) went back a day at every wrap and never moved. Never read
 * {@code Level.getDayTime()} as a counter in this pack. A year is Serene Seasons' cycle where it runs, else
 * {@code seasons.yearDays}; where in the year a world starts, and any {@code /seasons set} or {@code /season set}, is
 * kept as an offset in the world's saved data, so the clock itself is never moved.</p>
 *
 * <p><b>Serene Seasons</b> ({@code compat.sereneseasons}) is driven by this clock when it is installed
 * ({@code seasons.driveSereneSeasons}): its own advance is stood down and its counter set from here, with its sync and
 * events as its {@code /season set} does. Its seasonal temperature and precipitation are what {@link #temperature} and
 * {@link #precipitation} answer, so Camafy's local weather snows where Serene Seasons' winter is cold. Without it the
 * season changes no biome: it is a calendar other mods read (More Weathers weighs its weathers by it).</p>
 *
 * @since 0.1.59
 */
public final class Seasons {
    /** The client's synced seasons, set by Camafy's client half. */
    public interface ClientSource {
        @Nullable
        SeasonState state(Level level);
    }

    @Nullable
    private static volatile ClientSource clientSource;

    private Seasons() {
    }

    public static void setClientSource(ClientSource source) {
        clientSource = source;
    }

    /** Whether Serene Seasons is installed (and reachable). */
    public static boolean sereneSeasons() {
        return SereneSeasons.available();
    }

    /** Whether Camafy's seasons run at all ({@code seasons.mode}). */
    public static boolean enabled() {
        return switch (SeasonConfig.mode()) {
            case OFF -> false;
            case ON -> true;
            case AUTO -> SereneSeasons.available();
        };
    }

    /** Whether this world has seasons (server side; a client asks {@link #state}). */
    public static boolean runsIn(Level level) {
        if (!enabled()) return false;
        if (SereneSeasons.available()) return SereneSeasons.whitelisted(level);
        return Dimensions.matches(level, SeasonConfig.dimensions());
    }

    /** Where this world is in its year, or null where there are no seasons. Both sides. */
    @Nullable
    public static SeasonState state(Level level) {
        if (level instanceof ServerLevel server) return runsIn(server) ? SeasonClock.state(server) : null;
        ClientSource source = clientSource;
        return level.isClientSide && source != null ? source.state(level) : null;
    }

    /**
     * The biome's temperature at {@code pos} this season: Serene Seasons' where it runs (its winters colder, tropical and
     * blacklisted biomes unchanged), vanilla's height-adjusted temperature everywhere else.
     */
    public static float temperature(Level level, Holder<Biome> biome, BlockPos pos) {
        float t = SereneSeasons.temperature(level, biome, pos);
        return Float.isNaN(t) ? ((net.camacraft.camafy.mixin.BiomeTemperatureAccessor) (Object) biome.value()).camafy$temperature(pos) : t;
    }

    /** Vanilla's {@code warmEnoughToRain} at {@code pos} this season (rain, not snow). */
    public static boolean warmEnoughToRain(Level level, Holder<Biome> biome, BlockPos pos) {
        return temperature(level, biome, pos) >= 0.15F;
    }

    /**
     * What falls at {@code pos} this season, as vanilla's {@code Biome.getPrecipitationAt} with the season in it (a
     * temperate biome snowing in a Serene Seasons winter, a tropical one dry or wet at its peaks).
     */
    public static Biome.Precipitation precipitation(Level level, Holder<Biome> biome, BlockPos pos) {
        Biome.Precipitation p = SereneSeasons.precipitation(level, biome, pos);
        return p != null ? p : biome.value().getPrecipitationAt(pos);
    }
}
