package net.camacraft.camafy.weather;

import net.camacraft.camafy.weather.impl.CellImpl;
import net.camacraft.camafy.weather.impl.LevelWeather;
import net.camacraft.camafy.weather.impl.LevelWeatherSlot;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.camacraft.camafy.weather.impl.WeatherSource;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * Local weather: the registry of weather types, per-position queries (both sides), and control of
 * the server's cells. See the package documentation for how vanilla's weather follows the cells.
 * <pre>{@code
 * LocalWeather here = Weathers.at(level, player.blockPosition());
 * if (here.has(HAIL.id()) && Shelter.isExposed(player)) ...
 * boolean wet = level.isRainingAt(pos);         // vanilla's own check is local too
 * }</pre>
 */
public final class Weathers {
    private static final Map<ResourceLocation, WeatherType> TYPES = new ConcurrentHashMap<>();
    private static final List<WeatherType> ORDERED = new CopyOnWriteArrayList<>();
    private static volatile BackgroundMode backgroundMode = BackgroundMode.VANILLA;

    private Weathers() {}

    // ---- registry -----------------------------------------------------------------------------

    /**
     * Registers a weather type. Call during mod construction or common setup, on both sides.
     * Returns the type, for a {@code static final} field.
     */
    public static WeatherType register(WeatherType type) {
        Objects.requireNonNull(type, "type");
        if (TYPES.putIfAbsent(type.id(), type) != null) {
            throw new IllegalStateException("Weather type " + type.id() + " is already registered");
        }
        ORDERED.add(type);
        return type;
    }

    public static Optional<WeatherType> type(ResourceLocation id) {
        return Optional.ofNullable(TYPES.get(id));
    }

    /** Every registered type, in registration order. */
    public static Collection<WeatherType> types() {
        return Collections.unmodifiableList(ORDERED);
    }

    // ---- the background -----------------------------------------------------------------------

    /** Whether vanilla's global cycle runs as the background weather (default) or is switched off. */
    public static void setBackgroundMode(BackgroundMode mode) {
        backgroundMode = Objects.requireNonNull(mode, "mode");
    }

    public static BackgroundMode backgroundMode() {
        return backgroundMode;
    }

    /** Vanilla's global weather in {@code level}, with no cell counted. */
    public static VanillaWeather background(Level level) {
        return VanillaWeather.of(level);
    }

    // ---- per-position queries (client and server) --------------------------------------------

    /** Everything about the weather at a block (its centre column, at its height). */
    public static LocalWeather at(Level level, BlockPos pos) {
        return at(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
    }

    public static LocalWeather at(Level level, double x, double y, double z) {
        VanillaWeather background = VanillaWeather.of(level);
        List<LocalWeather.Sample> samples = new ArrayList<>(2);
        WeatherSource src = WeatherHooks.source(level);
        if (src != null && !src.isEmpty()) {
            for (WeatherCell cell : src.candidates(x, z)) {
                float i = cell.intensityAt(x, y, z);
                if (i > 0.0F) samples.add(new LocalWeather.Sample(cell, i));
            }
        }
        float rain = withContext(level, x, y, z, () -> level.getRainLevel(1.0F));
        float thunder = withContext(level, x, y, z, () -> level.getThunderLevel(1.0F));
        LevelWeatherSlot slot = WeatherHooks.slot(level);
        slot.darkDepth++;
        float darkening;
        try {
            darkening = withContext(level, x, y, z, () -> level.getRainLevel(1.0F) + level.getThunderLevel(1.0F));
        } finally {
            slot.darkDepth--;
        }
        BlockPos pos = BlockPos.containing(x, y, z);
        Precipitation kind = WeatherHooks.precipitationAt(level, pos);
        return new LocalWeather(background, List.copyOf(samples), rain, thunder, darkening, kind,
                Shelter.isExposed(level, x, y, z), Wind.at(level, x, y, z));
    }

    /** The strongest intensity of cells of {@code type} at the block, 0 if none (cheaper than {@link #at}). */
    public static float intensity(Level level, BlockPos pos, ResourceLocation type) {
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return 0.0F;
        double x = pos.getX() + 0.5, y = pos.getY(), z = pos.getZ() + 0.5;
        float best = 0.0F;
        for (WeatherCell cell : src.candidates(x, z)) {
            if (cell.typeId().equals(type)) best = Math.max(best, cell.intensityAt(x, y, z));
        }
        return best;
    }

    /**
     * The strongest intensity of what falls from cells of {@code type} at the block ({@link WeatherCell#precipitationIntensityAt}:
     * 0 under an overcast cell), 0 if none.
     *
     * @since 0.1.60
     */
    public static float precipitation(Level level, BlockPos pos, ResourceLocation type) {
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return 0.0F;
        double x = pos.getX() + 0.5, y = pos.getY(), z = pos.getZ() + 0.5;
        float best = 0.0F;
        for (WeatherCell cell : src.candidates(x, z)) {
            if (cell.typeId().equals(type)) best = Math.max(best, cell.precipitationIntensityAt(x, y, z));
        }
        return best;
    }

    /**
     * What falls at the block, resolved ({@link Precipitation#RAIN}, {@link Precipitation#SNOW} or
     * {@link Precipitation#NONE}), whether or not anything falls right now: the deciding cell's rule through its type's
     * snow line ({@link WeatherType#snowLine}), else the biome's with the season in it. Both sides. Cheaper than
     * {@link #at}.
     *
     * @since 0.1.64
     */
    public static Precipitation precipitationAt(Level level, BlockPos pos) {
        return WeatherHooks.precipitationAt(level, pos);
    }

    /** The rain level vanilla sees at the block, 0 to 1. */
    public static float rainLevelAt(Level level, BlockPos pos) {
        return withContext(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, () -> level.getRainLevel(1.0F));
    }

    /** Vanilla's {@code isThundering}, at the block. */
    public static boolean isThunderingAt(Level level, BlockPos pos) {
        return withContext(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, level::isThundering);
    }

    /** Vanilla's {@code isRainingAt} (which Camafy already makes local). */
    public static boolean isRainingAt(Level level, BlockPos pos) {
        return level.isRainingAt(pos);
    }

    /** Like {@code isRainingAt}, for snow: it rains here, what falls is snow, and the block is out under the sky. */
    public static boolean isSnowingAt(Level level, BlockPos pos) {
        if (rainLevelAt(level, pos) <= 0.2F) return false;
        if (WeatherHooks.precipitationAt(level, pos) != Precipitation.SNOW) return false;
        return Shelter.isExposed(level, pos);
    }

    /**
     * Whether local weather happens in the level at all: a natural dimension type with sky light and no ceiling, or one
     * the config names in ({@code weather.alsoIn}), and never one it names out ({@code weather.neverIn}). The default
     * of every type's spawn rules, and what a weather mod's base wind and its own spawners should ask. Since 0.1.115.
     */
    public static boolean localWeatherAllowed(Level level) {
        return WeatherDimensions.allowed(level);
    }

    /** Every cell the level knows (the server's, or the ones a client was sent). */
    public static List<WeatherCell> cells(Level level) {
        WeatherSource src = level instanceof ServerLevel server ? LevelWeather.of(server) : WeatherHooks.source(level);
        return src == null ? List.of() : List.copyOf(src.cells());
    }

    /** The cells whose edge is within {@code range} blocks of the column, nearest edge first. */
    public static List<WeatherCell> cellsNear(Level level, double x, double z, double range) {
        List<WeatherCell> near = new ArrayList<>();
        for (WeatherCell c : cells(level)) {
            if (-c.insideBy(x, z) <= range) near.add(c);
        }
        near.sort(Comparator.comparingDouble(c -> -c.insideBy(x, z)));
        return near;
    }

    /**
     * Runs {@code query} with the level's weather context at a position, so vanilla's position-less
     * weather getters ({@code getRainLevel}, {@code isRaining}, {@code isThundering}) answer for it.
     * For calling code you don't control, or vanilla's own getters at a place of your choosing.
     */
    public static <T> T withContext(Level level, double x, double y, double z, Supplier<T> query) {
        LevelWeatherSlot s = WeatherHooks.slot(level);
        Entity oldEntity = s.ctxEntity;
        boolean oldHasPos = s.ctxHasPos;
        double ox = s.ctxX, oy = s.ctxY, oz = s.ctxZ;
        s.setPos(x, y, z);
        try {
            return query.get();
        } finally {
            s.ctxEntity = oldEntity;
            s.ctxHasPos = oldHasPos;
            s.ctxX = ox;
            s.ctxY = oy;
            s.ctxZ = oz;
        }
    }

    public static <T> T withContext(Level level, BlockPos pos, Supplier<T> query) {
        return withContext(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, query);
    }

    /** Runs {@code query} with every cell ignored: vanilla's weather getters answer with the background. */
    public static <T> T withoutContext(Level level, Supplier<T> query) {
        LevelWeatherSlot s = WeatherHooks.slot(level);
        s.bypassDepth++;
        try {
            return query.get();
        } finally {
            s.bypassDepth--;
        }
    }

    /**
     * How much the sky darkens at a position, in vanilla's units: 0 not at all, 1 like rain (the
     * sun and moon gone behind cloud), 2 like a thunderstorm on top. The local weather's sky
     * darkening ({@link WeatherType.Builder#skyDarkening}) blended over vanilla's own rain and
     * thunder: what vanilla's sky, fog, light, sun, moon and stars go by under Camafy (a sun shower
     * rains under a blue sky: 0). For a mod that draws its own sky bodies (VS Genesis's star and
     * planets) and would otherwise draw them through a storm.
     *
     * @since 0.1.15
     */
    public static float skyDarkeningAt(Level level, double x, double y, double z, float partialTick) {
        LevelWeatherSlot s = WeatherHooks.slot(level);
        boolean suppressed = s.suppressRainOnce;
        s.suppressRainOnce = false;
        WeatherHooks.beginDarkening(level);
        try {
            return withContext(level, x, y, z, () -> level.getRainLevel(partialTick) + level.getThunderLevel(partialTick));
        } finally {
            WeatherHooks.endDarkening(level);
            s.suppressRainOnce = suppressed;
        }
    }

    /**
     * How much the local weather hides the sky's bodies at a position beyond its darkening, 0 to 1:
     * the strongest {@link WeatherType.Builder#skyCover} times intensity among the cells there.
     * Fog, smog, a sandstorm or a blizzard hide the sun, moon, stars, auroras and meteors without
     * darkening the sky the way a storm does; a mod that draws sky bodies takes the larger of this
     * and {@link #skyDarkeningAt}. 0 on a client that lacks the cell's type.
     *
     * @since 0.1.16
     */
    public static float skyCoverAt(Level level, double x, double y, double z, float partialTick) {
        WeatherSource src = WeatherHooks.source(level);
        if (src == null || src.isEmpty()) return 0.0F;
        float best = 0.0F;
        for (WeatherCell cell : src.candidates(x, z)) {
            WeatherType type = cell.type();
            if (type == null || type.skyCover() <= 0.0F) continue;
            float i = cell.ambienceIntensityAt(x, y, z, partialTick);
            if (i > 0.0F) best = Math.max(best, type.skyCover() * i);
        }
        return Math.min(1.0F, best);
    }

    // ---- server control -----------------------------------------------------------------------

    /**
     * Starts a cell. Fires {@link WeatherEvent.CellStart}; returns null if a listener cancelled it.
     * Server thread only.
     */
    public static @Nullable ServerWeatherCell spawn(ServerLevel level, CellSpec spec) {
        return LevelWeather.of(level).spawn(spec, WeatherEvent.Cause.API);
    }

    public static @Nullable ServerWeatherCell cell(ServerLevel level, long id) {
        return LevelWeather.of(level).byId(id);
    }

    /** The server's live cells in {@code level}. */
    public static List<ServerWeatherCell> serverCells(ServerLevel level) {
        return List.copyOf(LevelWeather.of(level).cells());
    }

    /**
     * Keeps natural weather from starting in the level for {@code ticks} ({@code /weather clear <duration>}
     * does this): the spawner skips its checks until then; cells started by command or API still start.
     * 0 ends a calm early.
     */
    public static void calm(ServerLevel level, int ticks) {
        LevelWeather.of(level).calm(ticks);
    }

    /** Whether a calm (see {@link #calm}) is running in the level. */
    public static boolean isCalm(ServerLevel level) {
        return LevelWeather.of(level).isCalm();
    }

    /** Ticks of calm left in the level, 0 when none. */
    public static int calmRemaining(ServerLevel level) {
        return LevelWeather.of(level).calmRemaining();
    }

    /**
     * The registered type that stands in for vanilla's rain or thunderstorm as local weather, if a mod
     * registered one (More Weathers' {@code moreweathers:rain} and {@code moreweathers:thunderstorm}):
     * a type whose path is {@code rain}, or {@code thunderstorm} / {@code thunder}, else the first whose
     * profile rains (and thunders, for {@link VanillaWeather#THUNDER}). Empty for {@link VanillaWeather#CLEAR}
     * or when nothing fits. {@code /weather rain here} and {@code /weather thunder here} start a cell of it.
     */
    public static Optional<WeatherType> typeLike(VanillaWeather weather) {
        if (weather == VanillaWeather.CLEAR) return Optional.empty();
        boolean thunder = weather == VanillaWeather.THUNDER;
        for (WeatherType t : types()) {
            String path = t.id().getPath();
            if (thunder ? (path.equals("thunderstorm") || path.equals("thunder")) : path.equals("rain")) return Optional.of(t);
        }
        for (WeatherType t : types()) {
            if (t.profile().rain() >= 0.2F && (thunder ? t.profile().thunder() >= 0.2F : t.profile().thunder() < 0.2F)) return Optional.of(t);
        }
        return Optional.empty();
    }

    /** Ends every cell in the level (of one type, if given); they fade out. Returns how many. */
    public static int endAll(ServerLevel level, @Nullable ResourceLocation type) {
        return LevelWeather.of(level).endAll(type, WeatherEvent.Cause.API);
    }

    /** Ends the cells whose area covers the block (fading in or not). Returns how many. */
    public static int endAt(ServerLevel level, BlockPos pos) {
        int n = 0;
        for (CellImpl c : new ArrayList<>(LevelWeather.of(level).cells())) {
            if (!c.ending() && c.covers(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)) {
                c.end();
                n++;
            }
        }
        return n;
    }
}
