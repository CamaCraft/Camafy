package net.camacraft.camafy.compat.sereneseasons;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * The one bridge to Serene Seasons 9.x ({@code sereneseasons}, Forge 1.20.1), by reflection: Camafy neither needs nor
 * bundles it. Its public API ({@code SeasonHelper}) has no way to drive its clock, and its seasonal temperature lives
 * in {@code sereneseasons.season.SeasonHooks} (its biome mixins use it; {@code Biome.getTemperature} and
 * {@code warmEnoughToRain} stay vanilla), so those internals are read here: the per-level counter in its saved data
 * ({@code SeasonSavedData.seasonCycleTicks}), its sync and season-change event ({@code SeasonHandler.sendSeasonUpdate}),
 * its cycle length ({@code SeasonTime.ZERO.getCycleDuration()}), its dimension whitelist and the seasonal hooks.
 * Anything that fails to resolve leaves the bridge off with one warning, and Camafy behaves as without the mod.
 *
 * @since 0.1.59
 */
public final class SereneSeasons {
    /** Serene Seasons' biomes that never change with the season (oceans, rivers, caves). */
    public static final TagKey<Biome> BLACKLISTED_BIOMES = TagKey.create(Registries.BIOME, new ResourceLocation("sereneseasons", "blacklisted_biomes"));

    private static volatile Boolean available;
    private static MethodHandle getSavedData, sendUpdate, cycleDuration, temperature, precipitation, whitelisted;
    private static Field cycleTicks, seasonsConfig;
    private static Object zeroTime;

    private SereneSeasons() {
    }

    /** Whether Serene Seasons is installed and the bridge resolved. */
    public static boolean available() {
        Boolean a = available;
        if (a == null) {
            synchronized (SereneSeasons.class) {
                if (available == null) available = ModList.get() != null && ModList.get().isLoaded("sereneseasons") && resolve();
                a = available;
            }
        }
        return a;
    }

    private static boolean resolve() {
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> handler = Class.forName("sereneseasons.season.SeasonHandler");
            Class<?> savedData = Class.forName("sereneseasons.season.SeasonSavedData");
            Class<?> time = Class.forName("sereneseasons.season.SeasonTime");
            Class<?> hooks = Class.forName("sereneseasons.season.SeasonHooks");
            Class<?> config = Class.forName("sereneseasons.init.ModConfig");
            getSavedData = lookup.findStatic(handler, "getSeasonSavedData", MethodType.methodType(savedData, Level.class));
            sendUpdate = lookup.findStatic(handler, "sendSeasonUpdate", MethodType.methodType(void.class, Level.class));
            cycleTicks = savedData.getField("seasonCycleTicks");
            zeroTime = time.getField("ZERO").get(null);
            cycleDuration = lookup.findVirtual(time, "getCycleDuration", MethodType.methodType(int.class));
            temperature = lookup.findStatic(hooks, "getBiomeTemperature", MethodType.methodType(float.class, Level.class, Holder.class, BlockPos.class));
            precipitation = lookup.findStatic(hooks, "getPrecipitationAtSeasonal",
                    MethodType.methodType(Biome.Precipitation.class, Level.class, Holder.class, BlockPos.class));
            seasonsConfig = config.getField("seasons");
            whitelisted = lookup.findVirtual(seasonsConfig.getType(), "isDimensionWhitelisted", MethodType.methodType(boolean.class, ResourceKey.class));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] Serene Seasons is installed but its season clock and hooks couldn't be reached ({});"
                    + " Camafy's seasons run without it", e.toString());
            return false;
        }
    }

    /** Whether Serene Seasons runs seasons in this level ({@code whitelisted_dimensions} in its {@code seasons.toml}). */
    public static boolean whitelisted(Level level) {
        if (!available()) return false;
        try {
            // read each time: Serene Seasons replaces its config object when the file is reloaded
            return (boolean) whitelisted.invoke(seasonsConfig.get(null), level.dimension());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Serene Seasons' year in day-time ticks: {@code day_duration} times {@code sub_season_duration} times 12. */
    public static int cycleDuration() {
        try {
            return (int) cycleDuration.invoke(zeroTime);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** The level's season counter (server only), or -1. */
    public static int cycleTicks(Level level) {
        Object data = savedData(level);
        if (data == null) return -1;
        try {
            return cycleTicks.getInt(data);
        } catch (IllegalAccessException e) {
            return -1;
        }
    }

    /**
     * Sets the level's season counter (server only) and tells Serene Seasons about it as its own {@code /season set}
     * does: saved, synced to every client, a season-change event when the sub-season changed.
     */
    public static void setCycleTicks(Level level, int ticks, boolean announce) {
        Object data = savedData(level);
        if (data == null) return;
        try {
            if (cycleTicks.getInt(data) != ticks) {
                cycleTicks.setInt(data, ticks);
                ((SavedData) data).setDirty();
            }
            if (announce) sendUpdate.invoke(level);
        } catch (Throwable t) {
            Camafy.LOGGER.debug("[Camafy] Serene Seasons' counter couldn't be set", t);
        }
    }

    @Nullable
    private static Object savedData(Level level) {
        if (!available() || level.isClientSide) return null;
        try {
            return getSavedData.invoke(level);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The biome's temperature at {@code pos} in the level's current sub-season (vanilla's where Serene Seasons doesn't
     * run: other dimensions, blacklisted biomes), or NaN without the bridge.
     */
    public static float temperature(Level level, Holder<Biome> biome, BlockPos pos) {
        if (!available()) return Float.NaN;
        try {
            return (float) temperature.invoke(level, biome, pos);
        } catch (Throwable t) {
            return Float.NaN;
        }
    }

    /**
     * What falls at {@code pos} this season, as Serene Seasons' own {@code isRainingAt} decides it: its seasonal rule
     * where it runs (a tropical biome in its dry or wet peak included), vanilla's elsewhere; null without the bridge.
     */
    @Nullable
    public static Biome.Precipitation precipitation(Level level, Holder<Biome> biome, BlockPos pos) {
        if (!available()) return null;
        if (!whitelisted(level) || biome.is(BLACKLISTED_BIOMES)) return biome.value().getPrecipitationAt(pos);
        try {
            return (Biome.Precipitation) precipitation.invoke(level, biome, pos);
        } catch (Throwable t) {
            return null;
        }
    }
}
