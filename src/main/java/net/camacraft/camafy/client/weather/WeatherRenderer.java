package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.WeatherCell;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import org.jetbrains.annotations.Nullable;

/**
 * How a weather type looks and sounds. Every hook does nothing by default: a weather mod writes only
 * what its weather needs. Register with {@link ClientWeathers#register}, client side.
 *
 * <p>Two kinds of hook:
 * <ul>
 *   <li><b>At the camera</b> (sky, clouds, light, fog, overlay, post effect): called when the camera
 *   is inside at least one of the type's cells, with {@link WeatherView#intensity()} the strongest
 *   intensity there, so a change scaled by it fades in at the cell's edge and with its fade-in.
 *   Types are called in ascending priority, each seeing the previous one's result.</li>
 *   <li><b>Near the camera</b> (precipitation, particles, world rendering, sound, ticking): called
 *   while any of the type's cells is within {@link #range()} blocks of the camera, with the cells in
 *   {@link WeatherView#cells()}.</li>
 * </ul>
 * What vanilla's weather does (rain and snow sheets, splashes, rain sounds, sky/fog/light
 * darkening, lightning, shader packs' rain strength) already follows the cell's
 * {@code CellProfile}; these hooks are for everything on top.
 */
public interface WeatherRenderer {
    /** How far outside a cell's edge the "near the camera" hooks still run, blocks (default 64). */
    default double range() {
        return 64.0;
    }

    /**
     * Whether this type draws its own precipitation instead of vanilla's rain and snow where its
     * cells are (hail, ash, a coloured rain). Vanilla's sheet, splashes and rain sounds then fade out
     * across the cell's edge as its intensity rises. Default false: vanilla's rain or snow falls
     * wherever the cell's profile says it rains.
     */
    default boolean replacesVanillaPrecipitation() {
        return false;
    }

    // ---- at the camera -------------------------------------------------------------------------

    /** The sky colour ({@code ClientLevel.getSkyColor}, after vanilla's rain darkening). */
    default Vec3 skyColor(WeatherView view, Vec3 color) {
        return color;
    }

    /**
     * The cloud colour ({@code ClientLevel.getCloudColor}); Backported Clouds reads it too. Not asked while clouds
     * are shaded per cell ({@link #cloudShade}, {@code render.stormClouds}): then the clouds over each cell take
     * that cell's shade wherever the camera is.
     */
    default Vec3 cloudColor(WeatherView view, Vec3 color) {
        return color;
    }

    // ---- anywhere ---------------------------------------------------------------------------------

    /**
     * How the clouds over a cell of this type look from anywhere: dark over a storm, fading into the plain clouds
     * round it ({@code render.stormClouds}). Scaled by the cell's strength and fade on the way in and out. By
     * default the type's sky darkening as vanilla's rain and thunder darken clouds ({@link CloudShade#fromProfile});
     * {@link CloudShade#NONE} for none.
     *
     * @since 0.1.36
     */
    default CloudShade cloudShade(WeatherCell cell) {
        return CloudShade.fromProfile(cell.profile());
    }

    /**
     * The colour of lightning in a cell of this type, {@code 0xRRGGBB}, or -1 for vanilla's (the default): vanilla's
     * bolts that strike inside the cell are drawn in it and the sky flash after one takes it ({@link BoltColours}).
     *
     * @since 0.1.38
     */
    default int boltColor(WeatherCell cell) {
        return -1;
    }

    /**
     * The colour of one strike in a cell of this type ({@code 0xRRGGBB}, or -1 for vanilla's), from the strike's seed (the
     * same on every client): a storm's flashes may vary. By default the cell's one colour, {@link #boltColor(WeatherCell)}.
     *
     * @since 0.1.39
     */
    default int boltColor(WeatherCell cell, long seed) {
        return boltColor(cell);
    }

    /**
     * The sky's brightness factor ({@code ClientLevel.getSkyDarken}, 0.2 to 1), which the lightmap
     * uses for sky light: lower it for a darker world beyond what {@code skyDarkening} does.
     */
    default float skyBrightness(WeatherView view, float brightness) {
        return brightness;
    }

    /** The fog colour: change the event's red, green, blue. */
    default void fogColor(WeatherView view, ViewportEvent.ComputeFogColor event) {
    }

    /**
     * The fog distance and shape: change the event's near/far planes or shape (Camafy applies them;
     * don't cancel the event yourself). Called for both {@code event.getMode()}s, sky and terrain.
     */
    default void fog(WeatherView view, ViewportEvent.RenderFog event) {
    }

    /** Drawn over the world, under the HUD (above vanilla's vignette): sand in the eyes, frost, glare. */
    default void renderOverlay(WeatherView view, GuiGraphics graphics, float partialTick, int width, int height) {
    }

    /**
     * After the world is drawn and before the hand and HUD: the place for a screen-space post effect
     * (heat haze), e.g. a {@code PostChain} the renderer owns. Never called while an Oculus/Iris
     * shader pack is active: a pack replaces vanilla's pipeline, and vanilla post chains on its
     * targets are what packs break on.
     */
    default void renderPostEffect(WeatherView view) {
    }

    // ---- near the camera -----------------------------------------------------------------------

    /** Every client tick (spawning particles near the player, updating state). */
    default void clientTick(WeatherView view) {
    }

    /**
     * Inside vanilla's weather pass ({@code LevelRenderer.renderSnowAndRain}), where rain and snow
     * are drawn, so a shader pack treats it as weather. {@link WeatherView#lightTexture()} is set.
     * {@link PrecipitationSheet} draws a vanilla-style sheet.
     */
    default void renderPrecipitation(WeatherView view) {
    }

    /** With vanilla's rain particles ({@code LevelRenderer.tickRain}), once per tick: splashes, hailstones. */
    default void tickPrecipitation(WeatherView view) {
    }

    /**
     * At every {@link RenderLevelStageEvent} stage (check {@code event.getStage()}): mirages and fake
     * distant geometry ({@code AFTER_SKY} or {@code AFTER_SOLID_BLOCKS}), rain curtains seen from
     * afar ({@code AFTER_TRANSLUCENT_BLOCKS}).
     */
    default void renderLevelStage(WeatherView view, RenderLevelStageEvent event) {
    }

    /** The type's ambient loop, or null for none. */
    default @Nullable AmbientSound ambientSound() {
        return null;
    }
}
