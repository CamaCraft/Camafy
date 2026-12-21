package net.camacraft.camafy.light;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One dynamic light a mod gives the pack's dynamic lighting (Lively Lighting draws or places it): a point light shining all
 * round, or a spot light, a cone with a direction, an outer angle and a range. Positions are world coordinates at the
 * moment asked (a light on a Valkyrien Skies ship at its place in the world). {@code key} names the same light across
 * ticks, so fades and rebuilds follow it; {@code level} is 0 to 15; {@code rgb} is {@code 0xRRGGBB} or -1 for the
 * default colour (Colorful Lighting's for the thing, else white); {@code range} is the reach in blocks (0: the level for a
 * point, 32 for a spot). {@code glowEntity} and {@code glowLevel} (0.1.85): the entity that carries the light (and whoever
 * rides it) is drawn at least that bright while the light is given, lit by its own lamp without the world round it being lit:
 * a kart under its headlights, which point away from it, stays visible in the dark. -1 and 0 for none. Since 0.1.155
 * {@code rgb} may also be a {@link Rainbow} code ({@link #rainbow}): a colour that runs round the rainbow where the light is
 * drawn. Since Camafy 0.1.84.
 */
public record LightSource(long key, Vec3 pos, @Nullable Vec3 direction, float level, int rgb, float outerDegrees, float range,
                          int glowEntity, float glowLevel) {
    /** A point light of {@code level} at {@code pos}. */
    public static LightSource point(long key, Vec3 pos, float level) {
        return new LightSource(key, pos, null, level, -1, 0f, 0f, -1, 0f);
    }

    /** A spot light: a cone from {@code pos} along {@code direction} (need not be unit), {@code outerDegrees} wide, {@code range} long. */
    public static LightSource spot(long key, Vec3 pos, Vec3 direction, float outerDegrees, float range, float level) {
        return new LightSource(key, pos, direction.lengthSqr() > 1.0e-12 ? direction.normalize() : new Vec3(0, 0, 1), level, -1, outerDegrees, range, -1, 0f);
    }

    public LightSource color(int rgb) {
        return new LightSource(key, pos, direction, level, rgb, outerDegrees, range, glowEntity, glowLevel);
    }

    /**
     * This light with a colour that runs smoothly round the rainbow, once in {@code seconds} (2 at least), starting
     * {@code phase} of the way round (0 to 1). The colour is worked out where the light is drawn, every frame, from the game's
     * time: the provider gives the same light every tick and sends nothing more. Lights with the same period and phase are in
     * step. Light blocks placed for players without the client mod have no colour.
     *
     * @since 0.1.155
     */
    public LightSource rainbow(float seconds, float phase) {
        return color(Rainbow.code(seconds, phase));
    }

    /** {@link #rainbow(float, float)} once round in {@link Rainbow#DEFAULT_SECONDS}, starting at red. @since 0.1.155 */
    public LightSource rainbow() {
        return color(Rainbow.code());
    }

    /** Whether this light's colour runs round the rainbow. @since 0.1.155 */
    public boolean isRainbow() {
        return Rainbow.is(rgb);
    }

    /**
     * The colour this light is drawn in at a moment of a level's frame ({@code partialTick} 1 for the tick): its {@code rgb},
     * or a rainbow's colour then. -1 stays -1 (the default colour).
     *
     * @since 0.1.155
     */
    public int colorAt(net.minecraft.world.level.Level level, float partialTick) {
        return Rainbow.rgbAt(rgb, level, partialTick);
    }

    public LightSource range(float blocks) {
        return new LightSource(key, pos, direction, level, rgb, outerDegrees, blocks, glowEntity, glowLevel);
    }

    /**
     * The entity carrying this light, and its passengers, are drawn at least {@code level} bright (0 to 15) while the light is
     * given: lit by their own lamp, with nothing round them lit by it. For a lamp whose light points away from what carries it.
     *
     * @since 0.1.85
     */
    public LightSource glow(Entity carrier, float level) {
        return new LightSource(key, pos, direction, this.level, rgb, outerDegrees, range, carrier == null ? -1 : carrier.getId(), Math.max(0f, Math.min(15f, level)));
    }

    public boolean isSpot() {
        return direction != null && outerDegrees > 0f;
    }

    /** Whether something carrying this light asks to be drawn lit by it. */
    public boolean glows() {
        return glowEntity >= 0 && glowLevel > 0f;
    }

    /** The reach in blocks this light is drawn to. */
    public float reach() {
        if (range > 0f) return range;
        return isSpot() ? 32f : level;
    }
}
