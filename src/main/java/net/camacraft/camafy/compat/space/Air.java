package net.camacraft.camafy.compat.space;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.compat.gravity.GravitySources;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToDoubleBiFunction;

/**
 * Whether there is air at a place, for every mod that needs to know (the owner, 2026-10-12: a supersonic ship's shock
 * cone "was still visible on my ship even in space where there is no atmosphere/air"; Flow Fun! already judged a vacuum
 * for its liquids on its own).
 *
 * <p>Two questions, because they differ:</p>
 * <ul>
 *   <li>{@link #ambient}: does the place have an atmosphere of its own, the air a body moves through (sound carries,
 *   a shock wave forms, wind blows)? No in VS Genesis's space dimensions (the Great Unknown, subspace), Ad Astra's
 *   orbits ({@code PlanetApi.isSpace}) and the dimensions listed in {@code air.airlessDimensions} (the Moon and Mercury
 *   by default); yes everywhere else (Mars and Venus have thin and thick air of their own). A pocket of air an oxygen
 *   distributor keeps on a ship or base doesn't count: a ship flying through space moves through vacuum, whatever its
 *   cabin holds.</li>
 *   <li>{@link #breathable}: is there breathable air at the position? Where Ad Astra (or VS Genesis' Ad Astra bridge)
 *   says the dimension itself has no oxygen, its own answer at the position (a distributor's air counts; on the server:
 *   a client only knows the dimension's answer); everywhere else, {@link #ambient}.</li>
 * </ul>
 * Both fail soft: without Genesis or Ad Astra, or after their API changed, only the list decides. Off
 * ({@code air.airlessPlaces} in camafy-common.toml): there is air everywhere, for both.
 *
 * @since 0.1.37
 */
public final class Air {
    private static final Logger LOGGER = LogUtils.getLogger();

    private Air() {}

    /** The answer for a dimension, from Genesis, Ad Astra and the list (the list's own identity, to see it change). */
    private record Known(boolean airless, List<? extends String> fromList) {}

    private static final Map<ResourceKey<Level>, Known> AMBIENT = new ConcurrentHashMap<>();
    @Nullable private static volatile List<? extends String> parsedFrom;
    private static volatile Set<ResourceLocation> listed = Set.of();

    /** Whether Camafy judges airless places at all ({@code air.airlessPlaces}, default true). */
    public static boolean enabled() {
        return CamafyConfig.airlessPlaces();
    }

    /**
     * Whether {@code level} has an atmosphere of its own at {@code pos}: false in Genesis's space, Ad Astra's orbits and
     * the listed airless dimensions (see the class notes). Any thread; cheap (one map lookup per call after the first
     * in a dimension).
     */
    public static boolean ambient(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || !enabled()) return true;
        List<? extends String> list = CamafyConfig.airlessDimensions();
        ResourceKey<Level> dimension = level.dimension();
        Known known = AMBIENT.get(dimension);
        if (known == null || known.fromList() != list) {
            known = new Known(judgeAirless(level, list), list);
            AMBIENT.put(dimension, known);
        }
        return !known.airless();
    }

    /**
     * Whether there is breathable air at {@code pos} (see the class notes): Ad Astra's answer at the position where it
     * knows the dimension has no oxygen of its own (a distributor's bubble counts), else {@link #ambient}.
     */
    public static boolean breathable(@Nullable Level level, @Nullable BlockPos pos) {
        if (level == null || !enabled()) return true;
        if (pos != null && AdAstra.ready()) {
            Boolean dimension = AdAstra.oxygenIn(level);
            if (Boolean.FALSE.equals(dimension)) {
                Boolean here = AdAstra.oxygenAt(level, pos);
                if (here != null) return here;
            }
        }
        return ambient(level, pos);
    }

    /**
     * Whether {@code level} has breathable air of its own, wherever in it: false where it has no atmosphere
     * ({@link #ambient}) and where Ad Astra says the dimension has no oxygen (Mars, Venus: an atmosphere nobody can
     * breathe). An oxygen distributor's bubble is not looked at, so this is safe on any thread (a mob spawned while the
     * land generates); {@link #breathable} is the answer at a position, on the server thread.
     * @since 0.1.161
     */
    public static boolean breathableWorld(@Nullable Level level) {
        if (level == null || !enabled()) return true;
        if (AdAstra.ready() && Boolean.FALSE.equals(AdAstra.oxygenIn(level))) return false;
        return ambient(level, null);
    }

    /** How much of a breath the thin air of a world that has some hides: the rule of the mod that thins it. */
    @Nullable private static volatile ToDoubleBiFunction<Level, BlockPos> thinAir;

    /**
     * The rule for thin air: how little of a body's breath can be seen at a position, 0 (ordinary air) to 1 (none), in a
     * world that has an atmosphere (high above the overworld with Full Stop). Asked on both sides; one rule, the last given.
     * @since 0.1.167
     */
    public static void thinAirRule(ToDoubleBiFunction<Level, BlockPos> rule) {
        thinAir = rule;
    }

    /**
     * How much of a body's breath can be seen at {@code pos}, 0 to 1: none without breathable air ({@link #breathable}),
     * less and less as the air thins ({@link #thinAirRule}), else all of it. Whether it is cold enough is the caller's.
     * @since 0.1.167
     */
    public static double visibleBreath(@Nullable Level level, @Nullable BlockPos pos) {
        if (!breathable(level, pos)) return 0.0;
        ToDoubleBiFunction<Level, BlockPos> rule = thinAir;
        return rule == null || level == null || pos == null ? 1.0 : 1.0 - rule.applyAsDouble(level, pos);
    }

    private static boolean judgeAirless(Level level, List<? extends String> list) {
        if (listed(list).contains(level.dimension().location())) return true;
        if (GravitySources.isGenesisSpace(level)) return true;
        return AdAstra.ready() && Boolean.TRUE.equals(AdAstra.isSpace(level));
    }

    private static Set<ResourceLocation> listed(List<? extends String> list) {
        if (list != parsedFrom) {
            Set<ResourceLocation> ids = new HashSet<>();
            for (String entry : list) {
                ResourceLocation id = ResourceLocation.tryParse(entry.trim());
                if (id != null) ids.add(id);
            }
            listed = ids;
            parsedFrom = list;
        }
        return listed;
    }

    /** Ad Astra's planet and oxygen API, by name (nothing of Ad Astra is needed to build or run). */
    private static final class AdAstra {
        private static volatile boolean looked;
        @Nullable private static Object planetApi;
        @Nullable private static Object oxygenApi;
        @Nullable private static MethodHandle isSpace;
        @Nullable private static MethodHandle hasOxygenLevel;
        @Nullable private static MethodHandle hasOxygenAt;

        private static synchronized boolean ready() {
            if (!looked) {
                looked = true;
                if (!ModPresence.isLoaded("ad_astra")) return false;
                try {
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    Class<?> planets = Class.forName("earth.terrarium.adastra.api.planets.PlanetApi");
                    Class<?> oxygen = Class.forName("earth.terrarium.adastra.api.systems.OxygenApi");
                    planetApi = planets.getField("API").get(null);
                    oxygenApi = oxygen.getField("API").get(null);
                    isSpace = lookup.findVirtual(planets, "isSpace", MethodType.methodType(boolean.class, Level.class));
                    hasOxygenLevel = lookup.findVirtual(oxygen, "hasOxygen", MethodType.methodType(boolean.class, Level.class));
                    hasOxygenAt = lookup.findVirtual(oxygen, "hasOxygen", MethodType.methodType(boolean.class, Level.class, BlockPos.class));
                } catch (Throwable t) {
                    LOGGER.warn("[Camafy] Ad Astra's planet/oxygen API not found; airless places come from Genesis and air.airlessDimensions ({})", t.toString());
                    planetApi = null;
                }
            }
            return planetApi != null;
        }

        @Nullable
        static Boolean isSpace(Level level) {
            try {
                return (boolean) isSpace.invoke(planetApi, level);
            } catch (Throwable t) {
                disable(t);
                return null;
            }
        }

        @Nullable
        static Boolean oxygenIn(Level level) {
            try {
                return (boolean) hasOxygenLevel.invoke(oxygenApi, level);
            } catch (Throwable t) {
                disable(t);
                return null;
            }
        }

        @Nullable
        static Boolean oxygenAt(Level level, BlockPos pos) {
            try {
                return (boolean) hasOxygenAt.invoke(oxygenApi, level, pos);
            } catch (Throwable t) {
                disable(t);
                return null;
            }
        }

        private static synchronized void disable(Throwable t) {
            if (planetApi != null) LOGGER.warn("[Camafy] Ad Astra's planet/oxygen query failed; airless places come from Genesis and the list from now on", t);
            planetApi = null;
        }
    }
}
