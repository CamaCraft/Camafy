package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.CellProfile;
import net.minecraft.util.Mth;

/**
 * How the clouds over a weather cell look, seen from anywhere ({@link WeatherRenderer#cloudShade}): where the cell
 * is at full intensity a cloud's colour moves {@code amount} of the way to its own brightness (vanilla's luminance
 * weights) times {@code (r, g, b)}; from half the cell's radius out it fades back into the plain clouds round it,
 * gone at 1.6 radii ({@link CloudShading}). Vanilla's rain is {@code (0.6, 0.6, 0.6)} at 0.95, its thunderstorm about
 * {@code (0.12, 0.12, 0.12)} at 0.95 (vanilla darkens clouds by rain, then by thunder on top: a white cloud ends at
 * 0.15 in a full storm); a local thunderstorm's default here is {@value #THUNDER_BRIGHTNESS}, dark grey, since a
 * black patch against bright clouds looked like a hole in the sky. That is a cloud seen from under it: from above, the
 * cloud of a weather that rains or thunders loses its shade ({@link CloudShading}, {@code render.stormCloudsWhiteFromAbove}).
 *
 * @since 0.1.36
 */
public record CloudShade(float r, float g, float b, float amount) {
    public static final CloudShade NONE = new CloudShade(1.0F, 1.0F, 1.0F, 0.0F);

    public CloudShade {
        amount = Mth.clamp(amount, 0.0F, 1.0F);
    }

    /** A grey shade: clouds go to {@code brightness} times their luminance, by {@code amount}. */
    public static CloudShade grey(float brightness, float amount) {
        return new CloudShade(brightness, brightness, brightness, amount);
    }

    /** The same colour with another amount. */
    public CloudShade withAmount(float amount) {
        return new CloudShade(r, g, b, amount);
    }

    /**
     * What a type's sky darkening does to clouds, as vanilla darkens them by rain and thunder: none at 0, rain's
     * grey at 1, a thunderstorm's at 2 (and between). The default for every type.
     */
    public static CloudShade fromProfile(CellProfile profile) {
        float dark = profile.skyDarkening();
        if (dark <= 0.0F) return NONE;
        if (dark <= 1.0F) return grey(0.6F, 0.95F * dark);
        // a thunderstorm's clouds: dark grey, not vanilla's near-black 0.15 (vanilla darkens the whole sky's clouds
        // and the sky with them; a local cell's black patch against bright clouds looked like a hole, 2026-10-26)
        return grey(Mth.lerp(Math.min(1.0F, dark - 1.0F), 0.6F, THUNDER_BRIGHTNESS), 0.95F);
    }

    /** A full thunderstorm's cloud brightness over its own luminance (vanilla: about 0.15). */
    public static final float THUNDER_BRIGHTNESS = 0.3F;
}
