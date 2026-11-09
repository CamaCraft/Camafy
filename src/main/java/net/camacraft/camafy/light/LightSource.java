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
 * a kart under its headlights, which point away from it, stays visible in the dark. -1 and 0 for none. Since Camafy 0.1.84.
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
