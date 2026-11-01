package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.Precipitation;
import net.camacraft.camafy.weather.WeatherType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * A vanilla-style precipitation sheet with your own texture: the geometry, scrolling and lighting
 * of vanilla's rain or snow (a texture laid out like {@code textures/environment/rain.png} or
 * {@code snow.png}), drawn only where your cells are, fading with their intensity. Call it from
 * {@link WeatherRenderer#renderPrecipitation}:
 * <pre>{@code
 * private static final PrecipitationSheet HAIL = new PrecipitationSheet(id("textures/environment/hail.png"), PrecipitationSheet.Motion.RAIN, 1.6F);
 * public void renderPrecipitation(WeatherView view) { HAIL.render(view); }
 * }</pre>
 * Shader packs draw it with their weather program, like vanilla rain.
 */
public final class PrecipitationSheet {
    /** How the texture moves: straight down fast like rain, or slowly with a wobble like snow. */
    public enum Motion { RAIN, SNOW }

    /** A column's opacity, 0 to 1. */
    @FunctionalInterface
    public interface ColumnAlpha {
        float at(WeatherView view, int x, int y, int z);
    }

    /** The view's cells' intensity at the column: the default. */
    public static final ColumnAlpha CELL_INTENSITY = (view, x, y, z) -> view.intensityAt(x + 0.5, y, z + 0.5);

    /** The intensity of what falls at the column ({@link WeatherView#precipitationAt}): nothing under an overcast cell. @since 0.1.60 */
    public static final ColumnAlpha CELL_PRECIPITATION = (view, x, y, z) -> view.precipitationAt(x + 0.5, y, z + 0.5);

    /**
     * {@code alpha} only at columns where the view's type drops {@code kind} ({@link WeatherType#precipitationAt}: its
     * forced kind through its snow line, or the season's rule): an acid rain's green sheet where it rains and a snow
     * sheet where its snow line makes it snow. A view without a type counts as rain.
     *
     * @since 0.1.64
     */
    public static ColumnAlpha where(Precipitation kind, ColumnAlpha alpha) {
        return (view, x, y, z) -> {
            float a = alpha.at(view, x, y, z);
            if (a <= 0.0F) return 0.0F;
            WeatherType type = view.type();
            Precipitation falls = type == null ? Precipitation.RAIN : kindAt(view, type, x, y, z);
            return falls == kind ? a : 0.0F;
        };
    }

    /** What the type drops at a column, worked out once a client tick per type and column (a biome and a season lookup). */
    private static Precipitation kindAt(WeatherView view, WeatherType type, int x, int y, int z) {
        int tick = ClientWeatherHooks.ticks();
        if (tick != kindTick || view.level() != kindLevel) {
            KINDS.clear();
            kindTick = tick;
            kindLevel = view.level();
        }
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Precipitation> perType = KINDS.computeIfAbsent(type, t -> new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>());
        long key = net.minecraft.world.level.ChunkPos.asLong(x, z);
        Precipitation falls = perType.get(key);
        if (falls == null) {
            falls = type.precipitationAt(view.level(), new BlockPos(x, y, z));
            perType.put(key, falls);
        }
        return falls;
    }

    /** {@link #kindAt}'s answers this tick (render thread only). */
    private static final java.util.Map<WeatherType, it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Precipitation>> KINDS = new java.util.IdentityHashMap<>();
    private static int kindTick = Integer.MIN_VALUE;
    private static Object kindLevel;

    private final ResourceLocation texture;
    private final Motion motion;
    private final float speed;

    public PrecipitationSheet(ResourceLocation texture, Motion motion) {
        this(texture, motion, 1.0F);
    }

    /** @param speed how fast the texture scrolls, relative to vanilla's rain or snow */
    public PrecipitationSheet(ResourceLocation texture, Motion motion, float speed) {
        this.texture = Objects.requireNonNull(texture);
        this.motion = Objects.requireNonNull(motion);
        this.speed = speed;
    }

    /** Draws where the view's cells are, at their intensity. */
    public void render(WeatherView view) {
        render(view, CELL_INTENSITY);
    }

    /** Draws with your own per-column opacity. Only inside {@link WeatherRenderer#renderPrecipitation}. */
    public void render(WeatherView view, ColumnAlpha alpha) {
        LightTexture light = view.lightTexture();
        if (light == null) throw new IllegalStateException("PrecipitationSheet.render only works inside WeatherRenderer.renderPrecipitation");
        int style = motion == Motion.RAIN ? SheetRenderer.RAIN : SheetRenderer.SNOW;
        var cam = view.cameraPos();
        SheetRenderer.draw(view.level(), light, view.partialTick(), cam.x, cam.y, cam.z, ClientWeatherHooks.ticks(),
                texture, texture, speed, (x, z, at, out) -> {
                    float a = alpha.at(view, x, at.getY(), z);
                    if (a > 0) out[0] = style;
                    return a;
                });
    }
}
