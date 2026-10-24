package net.camacraft.camafy.weather.impl;

import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.Weathers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * What Camafy's weather mixins call. The position-less weather getters vanilla uses everywhere
 * ({@code Level.getRainLevel}, {@code getThunderLevel}, and through them {@code isRaining},
 * {@code isThundering}, sky darkness) answer for the level's weather <em>context</em>:
 * <ul>
 *   <li>on the server, the entity being ticked (bees, foxes, tridents, anything a mob's AI asks), the
 *   block being ticked (fire), or the chunk being ticked (lightning, snow layers, cauldrons, mob
 *   spawning);</li>
 *   <li>on the client, the camera (sky, fog, light, clouds, vanilla's rain sheet and sounds, shader
 *   packs' {@code rainStrength});</li>
 *   <li>with no context (server code that ticks the level itself: vanilla's weather cycle, sleeping,
 *   the weather packets sent at login, other mods' level-wide checks), the background weather.</li>
 * </ul>
 * With no cells in a level every hook returns vanilla's value after one null check.
 */
public final class WeatherHooks {
    /** Supplies the client's default context (the camera). Installed by Camafy's client setup. */
    public interface ClientCamera {
        /** The camera position if {@code level} is the level being rendered, else null. */
        @Nullable Vec3 position(Level level);
    }

    public static volatile @Nullable ClientCamera clientCamera;

    /**
     * Client: whether the calling thread is the render thread (installed by Camafy's client setup). Vanilla's weather
     * getters are called from other threads on the client too (AsyncParticles runs {@code tickRain}, block animations
     * and particles on its own workers); those answer at the camera from copies of their own and never touch the
     * slot's context, which belongs to the render thread.
     */
    public static volatile @Nullable java.util.function.BooleanSupplier clientRenderThread;

    /** A client level's getter called off the render thread. */
    private static boolean foreign(Level level) {
        if (!level.isClientSide()) return false;
        java.util.function.BooleanSupplier onRenderThread = clientRenderThread;
        return onRenderThread != null && !onRenderThread.getAsBoolean();
    }

    /** {@link #rainLevel} or {@link #thunderLevel} off the render thread: at the camera, the slot left alone. */
    private static float foreignLevel(Level level, float partialTick, float background, int mode) {
        WeatherSource src = slot(level).source;
        ClientCamera camera = clientCamera;
        if (src == null || src.isEmpty() || camera == null) return background;
        Vec3 p = camera.position(level);
        if (p == null) return background;
        WeatherCell[] cells = src.candidates(p.x, p.z);
        return cells.length == 0 ? background : WeatherMath.blend(cells, p.x, p.y, p.z, partialTick, background, mode);
    }

    private static final Map<Level, LevelWeatherSlot> FALLBACK = Collections.synchronizedMap(new WeakHashMap<>());

    private WeatherHooks() {}

    public static LevelWeatherSlot slot(Level level) {
        if (level instanceof WeatherLevelAccess access) return access.camafy$weatherSlot();
        // Only if the Level mixin failed to apply (the mixin config is not required).
        return FALLBACK.computeIfAbsent(level, l -> new LevelWeatherSlot());
    }

    public static @Nullable WeatherSource source(Level level) {
        return slot(level).source;
    }

    // ---- context ------------------------------------------------------------------------------

    public static void enterEntity(Level level, Entity entity) {
        LevelWeatherSlot s = slot(level);
        s.ctxEntity = entity;
        s.ctxHasPos = false;
    }

    public static void enterPos(Level level, BlockPos pos) {
        slot(level).setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
    }

    /** The chunk's centre column, at its surface (only looked up when the level has cells). */
    public static void enterChunk(ServerLevel level, LevelChunk chunk) {
        LevelWeatherSlot s = slot(level);
        WeatherSource src = s.source;
        if (src == null || src.isEmpty()) {
            s.ctxEntity = null;
            s.ctxHasPos = false;
            return;
        }
        int x = chunk.getPos().getMinBlockX() + 8, z = chunk.getPos().getMinBlockZ() + 8;
        int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        s.setPos(x, y, z);
    }

    public static void exit(Level level) {
        LevelWeatherSlot s = slot(level);
        s.ctxEntity = null;
        s.ctxHasPos = false;
    }

    /** Resolves the context into the slot's scratch position; false if there is none (background). */
    private static boolean resolve(Level level, LevelWeatherSlot s) {
        Entity e = s.ctxEntity;
        if (e != null) {
            s.qx = e.getX();
            s.qy = e.getY();
            s.qz = e.getZ();
            return true;
        }
        if (s.ctxHasPos) {
            s.qx = s.ctxX;
            s.qy = s.ctxY;
            s.qz = s.ctxZ;
            return true;
        }
        if (level.isClientSide()) {
            ClientCamera camera = clientCamera;
            Vec3 p = camera == null ? null : camera.position(level);
            if (p != null) {
                s.qx = p.x;
                s.qy = p.y;
                s.qz = p.z;
                return true;
            }
        }
        return false;
    }

    // ---- vanilla getters ------------------------------------------------------------------------

    /** {@code Level.getRainLevel}: {@code background} is vanilla's own value. */
    public static float rainLevel(Level level, float partialTick, float background) {
        if (foreign(level)) return foreignLevel(level, partialTick, background, WeatherMath.RAIN);
        LevelWeatherSlot s = slot(level);
        if (s.suppressRainOnce) {
            s.suppressRainOnce = false;
            return 0.0F;
        }
        WeatherSource src = s.source;
        if (src == null || s.bypassDepth > 0 || src.isEmpty() || !resolve(level, s)) return background;
        WeatherCell[] cells = src.candidates(s.qx, s.qz);
        if (cells.length == 0) return background;
        return WeatherMath.blend(cells, s.qx, s.qy, s.qz, partialTick, background, s.darkDepth > 0 ? WeatherMath.DARK_RAIN : WeatherMath.RAIN);
    }

    /** {@code Level.getThunderLevel}, before vanilla multiplies it by the rain level. */
    public static float thunderLevel(Level level, float partialTick, float background) {
        if (foreign(level)) return foreignLevel(level, partialTick, background, WeatherMath.THUNDER);
        LevelWeatherSlot s = slot(level);
        WeatherSource src = s.source;
        if (src == null || s.bypassDepth > 0 || src.isEmpty() || !resolve(level, s)) return background;
        WeatherCell[] cells = src.candidates(s.qx, s.qz);
        if (cells.length == 0) return background;
        return WeatherMath.blend(cells, s.qx, s.qy, s.qz, partialTick, background, s.darkDepth > 0 ? WeatherMath.DARK_THUNDER : WeatherMath.THUNDER);
    }

    /**
     * Start of {@code Level.isRainingAt(pos)}. Returns 1 or 0 to answer outright (a cell there forces
     * what falls), or -1 to let vanilla run with the context moved to {@code pos} (so its
     * {@code isRaining()} is the weather at {@code pos}, not at whatever is being ticked, and mods
     * that adjust the biome's precipitation there still apply). {@link #isRainingAtEnd} restores the
     * context.
     */
    public static int isRainingAtStart(Level level, BlockPos pos, float backgroundRain) {
        LevelWeatherSlot s = slot(level);
        WeatherSource src = s.source;
        boolean foreign = foreign(level);
        if (src == null || (!foreign && s.bypassDepth > 0) || src.isEmpty()) return -1;
        double x = pos.getX() + 0.5, y = pos.getY(), z = pos.getZ() + 0.5;
        WeatherCell[] cells = src.candidates(x, z);
        Precipitation kind = cells.length == 0 ? Precipitation.BIOME : WeatherMath.kind(cells, x, y, z, 1.0F);
        if (kind == Precipitation.BIOME) {
            // off the render thread vanilla's own test is done here, with the rain at pos, the context untouched
            if (foreign) return biomeRainingAt(level, pos, cells.length == 0 ? backgroundRain : WeatherMath.blend(cells, x, y, z, 1.0F, backgroundRain, WeatherMath.RAIN));
            s.push();
            s.setPos(x, y, z);
            return -1;
        }
        if (kind != Precipitation.RAIN) return 0;
        if (WeatherMath.blend(cells, x, y, z, 1.0F, backgroundRain, WeatherMath.RAIN) <= 0.2F) return 0;
        if (!level.canSeeSky(pos)) return 0;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) > pos.getY() ? 0 : 1;
    }

    public static void isRainingAtEnd(Level level) {
        if (!foreign(level)) slot(level).pop();
    }

    /** Vanilla's {@code isRainingAt} with {@code rain} for its rain level at {@code pos}: 1 or 0. */
    private static int biomeRainingAt(Level level, BlockPos pos, float rain) {
        if (rain <= 0.2F || !level.canSeeSky(pos)) return 0;
        if (level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, pos).getY() > pos.getY()) return 0;
        return level.getBiome(pos).value().getPrecipitationAt(pos) == net.minecraft.world.level.biome.Biome.Precipitation.RAIN ? 1 : 0;
    }

    /**
     * What falls at a position, resolved ({@link Precipitation#RAIN}, {@link Precipitation#SNOW} or
     * {@link Precipitation#NONE}), ignoring whether it is raining.
     */
    public static Precipitation precipitationAt(Level level, BlockPos pos) {
        WeatherSource src = source(level);
        Precipitation kind = Precipitation.BIOME;
        if (src != null && !src.isEmpty()) {
            double x = pos.getX() + 0.5, y = pos.getY(), z = pos.getZ() + 0.5;
            WeatherCell[] cells = src.candidates(x, z);
            if (cells.length > 0) kind = WeatherMath.kind(cells, x, y, z, 1.0F);
        }
        return kind.resolve(level.getBiome(pos).value(), pos);
    }

    // ---- snow and ice under SNOW cells --------------------------------------------------------------

    /**
     * End of {@code ServerLevel.tickChunk}. Vanilla already snows and freezes wherever the biome is
     * cold and it rains (the chunk's context makes that local). A {@link Precipitation#SNOW} cell
     * also snows where the biome is too warm: this adds vanilla's own snow-layer and ice step there,
     * at vanilla's rate (one column in 16 chunk ticks) and with its rules (block light under 10, snow
     * that can stand, water at an edge, the {@code snowAccumulationHeight} gamerule).
     */
    public static void afterChunkTick(ServerLevel level, LevelChunk chunk) {
        LevelWeatherSlot s = slot(level);
        WeatherSource src = s.source;
        // No weather in the level (the usual case): enterChunk left the context clear and there is no snow or ice to
        // lay, so one look and no writes for each of the ~300 chunks ticked round a player every tick (2026-10-23).
        // The source is published once per level and only fills or empties in the level's weather tick, never
        // inside a chunk's.
        if (src == null || src.isEmpty()) return;
        s.ctxEntity = null;
        s.ctxHasPos = false;
        if (!(src instanceof LevelWeather lw) || lw.random.nextInt(16) != 0) return;
        int x = chunk.getPos().getMinBlockX() + lw.random.nextInt(16), z = chunk.getPos().getMinBlockZ() + lw.random.nextInt(16);
        WeatherCell[] cells = lw.candidates(x + 0.5, z + 0.5);
        if (cells.length == 0) return;
        BlockPos top = new BlockPos(x, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1, z);
        if (WeatherMath.kind(cells, x + 0.5, top.getY(), z + 0.5, 1.0F) != Precipitation.SNOW) return;
        if (Weathers.withContext(level, top, () -> level.getRainLevel(1.0F)) <= 0.2F) return;
        if (!level.getBiome(top).value().warmEnoughToRain(top)) return;
        BlockPos below = top.below();
        if (level.isAreaLoaded(below, 1) && canFreeze(level, below)) {
            level.setBlockAndUpdate(below, Blocks.ICE.defaultBlockState());
        }
        int maxLayers = level.getGameRules().getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT);
        if (maxLayers > 0 && canSnow(level, top)) {
            BlockState state = level.getBlockState(top);
            if (state.is(Blocks.SNOW)) {
                int layers = state.getValue(SnowLayerBlock.LAYERS);
                if (layers < Math.min(maxLayers, 8)) {
                    BlockState more = state.setValue(SnowLayerBlock.LAYERS, layers + 1);
                    Block.pushEntitiesUp(state, more, level, top);
                    level.setBlockAndUpdate(top, more);
                }
            } else {
                level.setBlockAndUpdate(top, Blocks.SNOW.defaultBlockState());
            }
        }
    }

    /** {@code Biome.shouldSnow} without the temperature test. */
    private static boolean canSnow(ServerLevel level, BlockPos pos) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()) return false;
        if (level.getBrightness(LightLayer.BLOCK, pos) >= 10) return false;
        BlockState state = level.getBlockState(pos);
        return (state.isAir() || state.is(Blocks.SNOW))
                && Blocks.SNOW.defaultBlockState().canSurvive(level, pos);
    }

    /** {@code Biome.shouldFreeze(level, pos, true)} without the temperature test. */
    private static boolean canFreeze(ServerLevel level, BlockPos pos) {
        if (pos.getY() < level.getMinBuildHeight() || pos.getY() >= level.getMaxBuildHeight()) return false;
        if (level.getBrightness(LightLayer.BLOCK, pos) >= 10) return false;
        if (level.getFluidState(pos).getType() != Fluids.WATER
                || !(level.getBlockState(pos).getBlock() instanceof LiquidBlock)) return false;
        return !(level.isWaterAt(pos.west()) && level.isWaterAt(pos.east()) && level.isWaterAt(pos.north()) && level.isWaterAt(pos.south()));
    }

    // ---- client sky darkening mode ---------------------------------------------------------------

    public static void beginDarkening(Level level) {
        slot(level).darkDepth++;
    }

    public static void endDarkening(Level level) {
        LevelWeatherSlot s = slot(level);
        if (s.darkDepth > 0) s.darkDepth--;
    }
}
