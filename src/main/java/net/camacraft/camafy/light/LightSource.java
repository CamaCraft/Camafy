package net.camacraft.camafy.light;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One dynamic light a mod gives the pack's dynamic lighting (Lively Lighting draws or places it): a point light shining all
 * round, or a spot light, a cone with a direction, an outer angle and a range. Positions are world coordinates at the
 * moment asked (a light on a Valkyrien Skies ship at its place in the world). {@code key} names the same light across
 * ticks, so fades and rebuilds follow it; {@code level} is 0 to 15; {@code rgb} is {@code 0xRRGGBB} or -1 for the
 * default colour (Colorful Lighting's for the thing, else white); {@code range} is the reach in blocks (0: the level for a
 * point, 32 for a spot). Since Camafy 0.1.84.
 */
public record LightSource(long key, Vec3 pos, @Nullable Vec3 direction, float level, int rgb, float outerDegrees, float range) {
    /** A point light of {@code level} at {@code pos}. */
    public static LightSource point(long key, Vec3 pos, float level) {
        return new LightSource(key, pos, null, level, -1, 0f, 0f);
    }

    /** A spot light: a cone from {@code pos} along {@code direction} (need not be unit), {@code outerDegrees} wide, {@code range} long. */
    public static LightSource spot(long key, Vec3 pos, Vec3 direction, float outerDegrees, float range, float level) {
        return new LightSource(key, pos, direction.lengthSqr() > 1.0e-12 ? direction.normalize() : new Vec3(0, 0, 1), level, -1, outerDegrees, range);
    }

    public LightSource color(int rgb) {
        return new LightSource(key, pos, direction, level, rgb, outerDegrees, range);
    }

    public LightSource range(float blocks) {
        return new LightSource(key, pos, direction, level, rgb, outerDegrees, blocks);
    }

    public boolean isSpot() {
        return direction != null && outerDegrees > 0f;
    }

    /** The reach in blocks this light is drawn to. */
    public float reach() {
        if (range > 0f) return range;
        return isSpot() ? 32f : level;
    }
}
