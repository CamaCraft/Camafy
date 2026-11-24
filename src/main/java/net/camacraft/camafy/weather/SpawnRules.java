package net.camacraft.camafy.weather;

import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Objects;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.Predicate;

/**
 * When and where cells of a weather type start on their own. Camafy's spawner runs every
 * {@link #CHECK_INTERVAL} ticks while {@code doWeatherCycle} is on. The world is split into
 * {@link #REGION_SIZE}-block square regions; every region with a player in it (spectators aside) is
 * an active area, and each active area rolls once per check for each type: on average
 * {@link #perDay()} cells start per in-game day per active area, however many players stand in it.
 * A roll that succeeds picks a point {@link #minDistance()} to {@link #maxDistance()} blocks from
 * one of the area's players, in a loaded chunk (the spawner never loads chunks), and the cell
 * starts there if every rule below passes at the point's surface.
 *
 * <p>A type may also start far from the players ({@link Builder#farDistance}, 0.1.38): a share of its rolls picks a
 * point anywhere in the ring out to that distance (evenly over its area), loaded or not. Nothing is loaded for it: an
 * unloaded point's surface is taken at sea level (the world generator's base height, {@link #surfaceAt}, only for a type
 * that rules on surface heights: it costs about 3 ms a column in a noise world) and its biome is the biome source's
 * ({@link #biomeAt}); conditions asked about such a point should read the biome through {@link #biomeAt} too.
 */
public final class SpawnRules {
    /** Ticks between spawn checks. */
    public static final int CHECK_INTERVAL = 200;
    /** Side of an active area, blocks. */
    public static final int REGION_SIZE = 512;
    /** Ticks in an in-game day. */
    public static final int DAY = 24000;

    /** A rule that can see anything at the chosen point: time of day, the background weather, a season. */
    @FunctionalInterface
    public interface SpawnCondition {
        boolean test(ServerLevel level, BlockPos surface, RandomSource random);
    }

    private final double perDay;
    private final Predicate<ServerLevel> dimensions;
    private final Predicate<Holder<Biome>> biomes;
    private final int minSurfaceY, maxSurfaceY;
    private final SpawnCondition condition;
    private final int maxPerDimension;
    private final double minSpacing;
    private final double minDistance, maxDistance;
    private final DoubleSupplier farDistance, farShare;

    private SpawnRules(Builder b) {
        this.perDay = b.perDay;
        this.dimensions = b.dimensions;
        this.biomes = b.biomes;
        this.minSurfaceY = b.minSurfaceY;
        this.maxSurfaceY = b.maxSurfaceY;
        this.condition = b.condition;
        this.maxPerDimension = b.maxPerDimension;
        this.minSpacing = b.minSpacing;
        this.minDistance = b.minDistance;
        this.maxDistance = b.maxDistance;
        this.farDistance = b.farDistance;
        this.farShare = b.farShare;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Average cells started per in-game day per active area. */
    public double perDay() { return perDay; }

    /** The chance one check starts a cell in one active area ({@code perDay × interval / day}, may exceed 1). */
    public double chancePerCheck() {
        return perDay * CHECK_INTERVAL / DAY;
    }

    public boolean allowsDimension(ServerLevel level) { return dimensions.test(level); }
    public boolean allowsBiome(Holder<Biome> biome) { return biomes.test(biome); }
    public boolean allowsSurface(int y) { return y >= minSurfaceY && y <= maxSurfaceY; }
    /** Whether the type rules on surface heights ({@link Builder#surfaceHeight}). @since 0.1.38 */
    public boolean rulesOnSurface() { return minSurfaceY != Integer.MIN_VALUE || maxSurfaceY != Integer.MAX_VALUE; }
    public boolean allows(ServerLevel level, BlockPos surface, RandomSource random) { return condition.test(level, surface, random); }
    public int maxPerDimension() { return maxPerDimension; }
    public double minSpacing() { return minSpacing; }
    public double minDistance() { return minDistance; }
    public double maxDistance() { return maxDistance; }
    /** How far from the player a far roll may go, blocks (at most {@link #maxDistance()}: no far rolls). @since 0.1.38 */
    public double farDistance() { return farDistance.getAsDouble(); }
    /** The share of rolls that are far rolls, 0 to 1. @since 0.1.38 */
    public double farShare() { return Mth.clamp(farShare.getAsDouble(), 0.0, 1.0); }

    /**
     * The biome at a position without loading or waiting for a chunk: the loaded chunk's, else what the biome source
     * puts there. For spawn conditions, which far rolls ask about unloaded points ({@code Level.getBiome} there can wait
     * on a chunk that is still being made).
     *
     * @since 0.1.38
     */
    public static Holder<Biome> biomeAt(ServerLevel level, BlockPos pos) {
        if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null) return level.getBiome(pos);
        return level.getUncachedNoiseBiome(QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()));
    }

    /**
     * The surface at a column (the first free block over the motion-blocking heightmap) without loading or waiting for
     * a chunk: the loaded chunk's, else the world generator's base height (terrain and water, no trees or buildings).
     * {@link Integer#MIN_VALUE} when the generator can't say.
     *
     * @since 0.1.38
     */
    public static int surfaceAt(ServerLevel level, int x, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk != null) return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) + 1;
        try {
            return level.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Types.MOTION_BLOCKING, level,
                    level.getChunkSource().randomState());
        } catch (RuntimeException e) {
            return Integer.MIN_VALUE;
        }
    }

    /**
     * Dimensions where local weather happens: sky light, no ceiling and (by default) a natural dimension type, the
     * overworld and its kind; see {@link WeatherDimensions#allowed}. Since 0.1.115 a pocket world such as DimDoors'
     * Limbo, which has a sky but is not natural, gets none.
     */
    public static boolean weatherDimension(Level level) {
        return WeatherDimensions.allowed(level);
    }

    public static final class Builder {
        private double perDay = 1.0;
        private Predicate<ServerLevel> dimensions = SpawnRules::weatherDimension;
        private Predicate<Holder<Biome>> biomes = b -> true;
        private int minSurfaceY = Integer.MIN_VALUE, maxSurfaceY = Integer.MAX_VALUE;
        private SpawnCondition condition = (level, surface, random) -> true;
        private int maxPerDimension = 16;
        private double minSpacing = -1;
        private double minDistance = 0, maxDistance = 192;
        private DoubleSupplier farDistance = () -> 0.0, farShare = () -> 0.0;

        private Builder() {}

        /** Average cells per in-game day per active area (default 1). */
        public Builder perDay(double perDay) {
            if (!(perDay >= 0)) throw new IllegalArgumentException("perDay must be >= 0");
            this.perDay = perDay;
            return this;
        }

        /** Only in these dimensions (default: {@link SpawnRules#weatherDimension}: a natural sky, no ceiling). */
        @SafeVarargs
        public final Builder dimensions(ResourceKey<Level>... keys) {
            Set<ResourceKey<Level>> set = Set.of(keys);
            this.dimensions = level -> set.contains(level.dimension());
            return this;
        }

        public Builder dimensions(Predicate<ServerLevel> rule) {
            this.dimensions = Objects.requireNonNull(rule);
            return this;
        }

        /** Only where the surface biome is in this tag (e.g. {@code Tags.Biomes.IS_DRY}, {@code BiomeTags.IS_BADLANDS}). */
        public Builder biomes(TagKey<Biome> tag) {
            this.biomes = b -> b.is(tag);
            return this;
        }

        public Builder biomes(Predicate<Holder<Biome>> rule) {
            this.biomes = Objects.requireNonNull(rule);
            return this;
        }

        /** Only where the surface (the motion-blocking heightmap) is within these heights. */
        public Builder surfaceHeight(int minY, int maxY) {
            this.minSurfaceY = minY;
            this.maxSurfaceY = maxY;
            return this;
        }

        public Builder when(SpawnCondition condition) {
            this.condition = Objects.requireNonNull(condition);
            return this;
        }

        /** At most this many live cells of the type per dimension (default 16). */
        public Builder maxPerDimension(int max) {
            this.maxPerDimension = max;
            return this;
        }

        /** No new cell closer than this to another cell of the type, centre to centre (default: twice the type's largest radius). */
        public Builder minSpacing(double blocks) {
            this.minSpacing = blocks;
            return this;
        }

        /** How far from the player the centre is chosen, blocks (default 0 to 192). */
        public Builder distance(double min, double max) {
            if (min < 0 || max < min) throw new IllegalArgumentException("distance: 0 <= min <= max");
            this.minDistance = min;
            this.maxDistance = max;
            return this;
        }

        /**
         * Far starts: with chance {@code share} a roll's point lies anywhere between {@link #distance}'s far end and
         * {@code max} blocks from the player, evenly over that ring's area, loaded or not (see the class comment).
         * Read at every roll, so both can come from a config.
         *
         * @since 0.1.38
         */
        public Builder farDistance(DoubleSupplier max, DoubleSupplier share) {
            this.farDistance = Objects.requireNonNull(max);
            this.farShare = Objects.requireNonNull(share);
            return this;
        }

        public SpawnRules build() {
            return new SpawnRules(this);
        }
    }
}
