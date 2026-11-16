package net.camacraft.camafy.season;

import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;
import java.util.Locale;

/**
 * The {@code [seasons]} section of {@code camafy-common.toml} ({@link Seasons}).
 *
 * @since 0.1.59
 */
public final class SeasonConfig {
    /** When Camafy's seasons run. */
    public enum Mode { AUTO, ON, OFF }

    private static ForgeConfigSpec.EnumValue<Mode> MODE;
    private static ForgeConfigSpec.IntValue YEAR_DAYS;
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> DIMENSIONS;
    private static ForgeConfigSpec.BooleanValue DRIVE_SERENE_SEASONS;
    private static ForgeConfigSpec.BooleanValue SERENE_SEASONS_WEATHER_TIMERS;

    private SeasonConfig() {}

    /** Defines the section on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("Seasons (season.Seasons): one season clock every mod reads (More Weathers' weather, Serene Seasons, Space",
                "Events' calendar). A year runs on the world's running day time, so /time add and sleeping move the season as",
                "they move the day, and nothing moves while doDaylightCycle is off. With VS Genesis that is Genesis' own clock",
                "(Genesis turns Level.getDayTime into the time of day, which wraps every day: Serene Seasons' own clock, which",
                "counts its changes, never got past one day there).").push("seasons");
        MODE = b.comment("auto: seasons run when Serene Seasons is installed; on: always (without Serene Seasons they change",
                        "only what reads Camafy's seasons, such as More Weathers' weather); off: never.")
                .defineEnum("mode", Mode.AUTO);
        YEAR_DAYS = b.comment("Days in a year without Serene Seasons (with it, its seasons.toml decides:",
                        "sub_season_duration x 12). 96 is Serene Seasons' default: 8 days a sub-season, 24 a season.")
                .defineInRange("yearDays", 96, 4, 100000);
        DIMENSIONS = b.comment("Worlds with seasons without Serene Seasons (ids, * wildcards, type:..., kind:...; with it, its",
                        "whitelisted_dimensions decides).")
                .defineListAllowEmpty("dimensions", List.of("kind:overworld"), o -> o instanceof String s && !s.isBlank());
        DRIVE_SERENE_SEASONS = b.comment("Serene Seasons' season counter follows Camafy's clock (its own advance stood down).",
                        "A /season set is kept: Camafy moves its clock to match. Off: Serene Seasons counts on its own, which",
                        "with VS Genesis never moves.")
                .define("driveSereneSeasons", true);
        SERENE_SEASONS_WEATHER_TIMERS = b.comment("Let Serene Seasons set vanilla's rain and thunder countdowns by the season while",
                        "Camafy's local weather runs the weather (More Weathers). Off: they are left alone (Serene Seasons",
                        "otherwise forces vanilla's rain off every tick all winter); More Weathers weighs its weathers by",
                        "the season itself.")
                .define("sereneSeasonsWeatherTimers", false);
        b.pop();
    }

    public static Mode mode() {
        String forced = System.getProperty("camafy.seasons");
        if (forced != null) {
            try {
                return Mode.valueOf(forced.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                // a typo in a -D flag falls back to the file
            }
        }
        return ConfigUtil.getOr(MODE, Mode.AUTO);
    }

    public static int yearDays() {
        return ConfigUtil.getOr(YEAR_DAYS, 96);
    }

    public static List<? extends String> dimensions() {
        return ConfigUtil.getOr(DIMENSIONS, List.of("kind:overworld"));
    }

    public static boolean driveSereneSeasons() {
        if (!net.camacraft.camafy.patch.Patches.isOn("serene_seasons_clock")) return false;
        return ConfigUtil.getOr(DRIVE_SERENE_SEASONS, true) && !"false".equalsIgnoreCase(System.getProperty("camafy.driveSereneSeasons"));
    }

    public static boolean sereneSeasonsWeatherTimers() {
        return ConfigUtil.getOr(SERENE_SEASONS_WEATHER_TIMERS, false);
    }
}
