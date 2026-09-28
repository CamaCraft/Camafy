package net.camacraft.camafy.client.weather;

import net.minecraft.client.renderer.LightTexture;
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
