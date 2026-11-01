package net.camacraft.camafy.weather;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A kind of local weather: what it does to vanilla's weather where it is (its {@link CellProfile}),
 * the size and life of its cells, when they start on their own, and its server-side behaviour
 * (wind, entity effects, per-cell ticking). How it looks is registered separately, on the client
 * ({@code client.weather.ClientWeathers}), so a type can ship without visuals and still drive
 * vanilla's rain, snow, darkening and shader-pack wetness.
 *
 * <pre>{@code
 * public static final WeatherType SANDSTORM = Weathers.register(WeatherType.builder(id("sandstorm"))
 *         .precipitation(Precipitation.NONE)          // stops the rain where it blows
 *         .skyDarkening(0.6F)
 *         .radius(96, 192).duration(4800, 9600).fade(300, 400)
 *         .drift(2, 6, WeatherType.Drift.WITH_WIND)
 *         .wind(CellWind.outflow(12)).windEffects(WindEffects.vanillaDrag())
 *         .spawns(SpawnRules.builder().perDay(2).biomes(Tags.Biomes.IS_DRY).build())
 *         .build());
 * }</pre>
 * Register during mod construction or {@code FMLCommonSetupEvent}, on both sides (the client uses
 * the type for wind and for its renderer; a client without the type still gets the vanilla part).
 */
public final class WeatherType {
    /** How a new cell's drift direction is chosen. */
    public enum Drift {
        /** A random direction, fixed for the cell's life. */
        RANDOM,
        /** Along the base wind at the cell's centre ({@link Wind#base}), re-aimed every few seconds; random while calm. */
        WITH_WIND
    }

    /** One registered entity effect. */
    public record EntityHook<E extends Entity>(Class<E> entityClass, int interval, EntityEffect<E> effect) {}

    private final ResourceLocation id;
    private final CellProfile profile;
    private final boolean clearedBySleep;
    private final double minRadius, maxRadius;
    private final float falloff;
    private final int minDuration, maxDuration;
    private final float minStrength, maxStrength;
    private final double minDrift, maxDrift;
    private final Drift drift;
    private final @Nullable SpawnRules spawns;
    private final @Nullable CellWind wind;
    private final WindEffects windEffects;
    private final List<EntityHook<?>> entityHooks;
    private final List<CellTicker> tickers;
    private final float skyCover;
    private final @Nullable RainDrink rainDrink;
    private final float snowLine;

    private WeatherType(Builder b) {
        this.id = b.id;
        float dark = Float.isNaN(b.skyDarkening) ? b.rain + b.thunder : b.skyDarkening;
        this.profile = new CellProfile(b.rain, b.thunder, dark, b.precipitation, b.replacesBackground, b.priority,
                b.minY, b.maxY, 1.0F / Math.max(1, b.fadeIn), 1.0F / Math.max(1, b.fadeOut), b.precipitationFloor, b.ambienceFloor);
        this.clearedBySleep = b.clearedBySleep != null ? b.clearedBySleep : (b.rain > 0 || b.thunder > 0);
        this.minRadius = b.minRadius;
        this.maxRadius = b.maxRadius;
        this.falloff = b.falloff;
        this.minDuration = b.minDuration;
        this.maxDuration = b.maxDuration;
        this.minStrength = b.minStrength;
        this.maxStrength = b.maxStrength;
        this.minDrift = b.minDrift;
        this.maxDrift = b.maxDrift;
        this.drift = b.drift;
        this.spawns = b.spawns;
        this.wind = b.wind;
        this.windEffects = b.windEffects;
        this.entityHooks = List.copyOf(b.entityHooks);
        this.tickers = List.copyOf(b.tickers);
        this.skyCover = b.skyCover;
        this.rainDrink = b.rainDrink;
        this.snowLine = b.snowLine;
    }

    public static Builder builder(ResourceLocation id) {
        return new Builder(id);
    }

    public ResourceLocation id() { return id; }
    public CellProfile profile() { return profile; }
    /** Whether sleeping through the night ends the cells covering the sleepers (default: if it rains or thunders). */
    public boolean clearedBySleep() { return clearedBySleep; }
    public double minRadius() { return minRadius; }
    public double maxRadius() { return maxRadius; }
    public float falloff() { return falloff; }
    public int minDuration() { return minDuration; }
    public int maxDuration() { return maxDuration; }
    public float minStrength() { return minStrength; }
    public float maxStrength() { return maxStrength; }
    /** Drift speed range, metres per second. */
    public double minDrift() { return minDrift; }
    public double maxDrift() { return maxDrift; }
    public Drift drift() { return drift; }
    public @Nullable SpawnRules spawns() { return spawns; }
    public @Nullable CellWind wind() { return wind; }
    public WindEffects windEffects() { return windEffects; }
    public List<EntityHook<?>> entityHooks() { return entityHooks; }
    public List<CellTicker> tickers() { return tickers; }
    /** How much a full-strength cell hides the sky's bodies beyond its darkening, 0 to 1 ({@link Builder#skyCover}). @since 0.1.16 */
    public float skyCover() { return skyCover; }
    /**
     * What drinking this type's rain does ({@link Builder#rainDrink}); null: its rain is water. Only asked where it
     * rains (Thirst Was Taken's rain drinking, through {@code compat.thirst.Thirst}). @since 0.1.36
     */
    public @Nullable RainDrink rainDrink() { return rainDrink; }

    /**
     * The temperature that decides rain or snow for this type's forced precipitation ({@link Builder#snowLine}), or NaN:
     * the forced kind falls at every temperature. @since 0.1.64
     */
    public float snowLine() { return snowLine; }

    /**
     * What a cell of this type drops at {@code pos}, resolved ({@link Precipitation#RAIN}, {@link Precipitation#SNOW} or
     * {@link Precipitation#NONE}): its rule, through its {@link #snowLine} for a forced kind and the season's
     * precipitation for {@link Precipitation#BIOME}. For a type's own visuals and effects (a blizzard's snow sheet and
     * freezing only where it snows); what falls at a place whatever the weather is {@link Weathers#precipitationAt}.
     *
     * @since 0.1.64
     */
    public Precipitation precipitationAt(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return profile.precipitation().resolve(level, level.getBiome(pos), pos, snowLine);
    }

    public double sampleRadius(RandomSource random) { return sample(random, minRadius, maxRadius); }
    public int sampleDuration(RandomSource random) { return minDuration >= maxDuration ? minDuration : Mth.nextInt(random, minDuration, maxDuration); }
    public float sampleStrength(RandomSource random) { return (float) sample(random, minStrength, maxStrength); }
    /** Metres per second. */
    public double sampleDrift(RandomSource random) { return sample(random, minDrift, maxDrift); }

    private static double sample(RandomSource random, double min, double max) {
        return max <= min ? min : min + random.nextDouble() * (max - min);
    }

    @Override
    public String toString() {
        return "WeatherType[" + id + "]";
    }

    public static final class Builder {
        private final ResourceLocation id;
        private float rain, thunder, skyDarkening = Float.NaN;
        private float precipitationFloor, ambienceFloor;
        private Precipitation precipitation = Precipitation.BIOME;
        private boolean replacesBackground = true;
        private int priority;
        private int minY = Integer.MIN_VALUE, maxY = Integer.MAX_VALUE;
        private int fadeIn = 200, fadeOut = 200;
        private @Nullable Boolean clearedBySleep;
        private double minRadius = 96, maxRadius = 192;
        private float falloff = 0.3F;
        private int minDuration = 12000, maxDuration = 24000;
        private float minStrength = 1, maxStrength = 1;
        private double minDrift, maxDrift;
        private Drift drift = Drift.RANDOM;
        private @Nullable SpawnRules spawns;
        private @Nullable CellWind wind;
        private WindEffects windEffects = WindEffects.NONE;
        private final List<EntityHook<?>> entityHooks = new ArrayList<>();
        private final List<CellTicker> tickers = new ArrayList<>();
        private float skyCover;
        private @Nullable RainDrink rainDrink;
        private float snowLine = Float.NaN;

        private Builder(ResourceLocation id) {
            this.id = Objects.requireNonNull(id, "id");
        }

        /** The rain level the cell drives at full intensity, 0 to 1 (vanilla rain: 1). Counts as rain above 0.2. Default 0. */
        public Builder rain(float level) {
            this.rain = Mth.clamp(level, 0, 1);
            return this;
        }

        /**
         * The thunder level at full intensity, 0 to 1 (a vanilla thunderstorm: 1). Thunder only counts
         * with rain (lightning, sleeping, trident channeling), as in vanilla. Default 0.
         */
        public Builder thunder(float level) {
            this.thunder = Mth.clamp(level, 0, 1);
            return this;
        }

        /** Rain and thunder at 1: a vanilla thunderstorm, local. */
        public Builder thunderstorm() {
            return rain(1).thunder(1);
        }

        /** What falls where it rains (default {@link Precipitation#BIOME}, vanilla's rule). */
        public Builder precipitation(Precipitation precipitation) {
            this.precipitation = Objects.requireNonNull(precipitation);
            return this;
        }

        /**
         * An overcast phase: below {@code precipitationFloor} of strength nothing falls and no thunder counts (the
         * rain and thunder rise from there to their full levels at 1), while the darkening and the cover already give
         * {@code ambienceFloor} of themselves at the faintest strength. So a cell held at a strength under the floor
         * is grey, foggy and dry, and the weather begins when its strength climbs past it. Defaults 0 and 0: the
         * strength scales everything, as before. Wind, sounds and a type's own particles still follow the plain
         * intensity ({@link WeatherCell#intensityAt}); what falls follows {@link WeatherCell#precipitationIntensityAt}.
         *
         * @since 0.1.60
         */
        public Builder overcast(float precipitationFloor, float ambienceFloor) {
            this.precipitationFloor = Mth.clamp(precipitationFloor, 0.0F, 0.95F);
            this.ambienceFloor = Mth.clamp(ambienceFloor, 0.0F, 1.0F);
            return this;
        }

        /**
         * How much the sky, fog, clouds and light darken, in vanilla units: 0 none, 1 like rain, 2 like a
         * thunderstorm. Default: rain + thunder, as vanilla. 0 with rain gives rain on a sunny day.
         */
        public Builder skyDarkening(float amount) {
            this.skyDarkening = Mth.clamp(amount, 0, 2);
            return this;
        }

        /**
         * The cell adds to the background weather instead of replacing it: the background's rain keeps
         * falling through fog or wind. By default a cell replaces it (blended at the edge).
         */
        /**
         * How much the cell, at full strength, hides the sun, moon, stars and anything drawn on them
         * beyond what its {@link #skyDarkening} already does: 0 (default) nothing more, 1 gone
         * altogether. For fog, smog, dust and white-outs, which hide the sky without darkening it
         * much. Read through {@link Weathers#skyCoverAt}.
         *
         * @since 0.1.16
         */
        public Builder skyCover(float cover) {
            this.skyCover = Mth.clamp(cover, 0.0F, 1.0F);
            return this;
        }

        public Builder overlay() {
            this.replacesBackground = false;
            return this;
        }

        /** Where cells overlap, the higher priority is layered on top (default 0). */
        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        /** Only blocks from {@code minY} to {@code maxY} inclusive are inside (default: every height). */
        public Builder height(int minY, int maxY) {
            if (maxY < minY) throw new IllegalArgumentException("height: maxY < minY");
            this.minY = minY;
            this.maxY = maxY;
            return this;
        }

        /** Fade-in and fade-out, ticks (default 200 each; vanilla rain fades in 100). */
        public Builder fade(int inTicks, int outTicks) {
            this.fadeIn = Math.max(1, inTicks);
            this.fadeOut = Math.max(1, outTicks);
            return this;
        }

        public Builder clearedBySleep(boolean cleared) {
            this.clearedBySleep = cleared;
            return this;
        }

        /** Cell radius range, blocks (default 96 to 192). */
        public Builder radius(double min, double max) {
            if (min <= 0 || max < min) throw new IllegalArgumentException("radius: 0 < min <= max");
            this.minRadius = min;
            this.maxRadius = max;
            return this;
        }

        /** The outer fraction of the radius over which intensity fades to 0 (default 0.3). */
        public Builder falloff(float fraction) {
            this.falloff = Mth.clamp(fraction, 0.001F, 1.0F);
            return this;
        }

        /** Lifetime range, ticks (default 12000 to 24000, vanilla rain's). */
        public Builder duration(int minTicks, int maxTicks) {
            if (minTicks <= 0 || maxTicks < minTicks) throw new IllegalArgumentException("duration: 0 < min <= max");
            this.minDuration = minTicks;
            this.maxDuration = maxTicks;
            return this;
        }

        /** Peak intensity range, 0 to 1 (default 1). */
        public Builder strength(float min, float max) {
            this.minStrength = Mth.clamp(min, 0, 1);
            this.maxStrength = Mth.clamp(Math.max(min, max), 0, 1);
            return this;
        }

        /** Drift speed range, metres per second (default 0: cells stay put). */
        public Builder drift(double minMetresPerSecond, double maxMetresPerSecond, Drift mode) {
            if (minMetresPerSecond < 0 || maxMetresPerSecond < minMetresPerSecond) throw new IllegalArgumentException("drift: 0 <= min <= max");
            this.minDrift = minMetresPerSecond;
            this.maxDrift = maxMetresPerSecond;
            this.drift = Objects.requireNonNull(mode);
            return this;
        }

        /** Natural spawning (default none: cells start only from commands and {@link Weathers#spawn}). */
        public Builder spawns(SpawnRules rules) {
            this.spawns = rules;
            return this;
        }

        public Builder wind(CellWind wind) {
            this.wind = wind;
            return this;
        }

        public Builder windEffects(WindEffects effects) {
            this.windEffects = Objects.requireNonNull(effects);
            return this;
        }

        /** Calls {@code effect} every {@code interval} ticks for each {@code entityClass} entity inside a cell. */
        public <E extends Entity> Builder entityEffect(Class<E> entityClass, int interval, EntityEffect<E> effect) {
            entityHooks.add(new EntityHook<>(Objects.requireNonNull(entityClass), Math.max(1, interval), Objects.requireNonNull(effect)));
            return this;
        }

        /**
         * What a player drinking this type's rain gets, where it rains (Thirst Was Taken lets a player looking straight
         * up drink rain): {@link RainDrink#WATER} (the default), {@link RainDrink#NOTHING}, or anything else (an acid's
         * burn). @since 0.1.36
         */
        public Builder rainDrink(RainDrink drink) {
            this.rainDrink = Objects.requireNonNull(drink);
            return this;
        }

        /**
         * For a forced {@link Precipitation#RAIN} or {@link Precipitation#SNOW}: what falls is snow where the season's
         * temperature at the column ({@code season.Seasons.temperature}: Serene Seasons' where it runs, vanilla's
         * height-adjusted biome temperature elsewhere) is below {@code temperature}, rain at or above it, on both sides
         * (the sheet, splashes and sounds, {@code isRainingAt}, snow layers). {@link Precipitation#VANILLA_SNOW_LINE}
         * agrees with vanilla's own rain or snow (a blizzard rains in summer, acid rain snows in a Serene Seasons
         * winter); a lower line keeps rain liquid below freezing (freezing rain). Unset (NaN): the forced kind at every
         * temperature, as before 0.1.64. Switch: {@code weather.forcedPrecipitationFollowsTheSnowLine}.
         *
         * @since 0.1.64
         */
        public Builder snowLine(float temperature) {
            this.snowLine = temperature;
            return this;
        }

        public Builder onTick(CellTicker ticker) {
            tickers.add(Objects.requireNonNull(ticker));
            return this;
        }

        public WeatherType build() {
            return new WeatherType(this);
        }
    }
}
