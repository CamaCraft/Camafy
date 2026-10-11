package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.CellProfile;
import net.minecraft.util.Mth;

/**
 * How the clouds over a weather cell look, seen from anywhere ({@link WeatherRenderer#cloudShade}): where the cell
 * is at full intensity a cloud's colour moves {@code amount} of the way to its own brightness (vanilla's luminance
 * weights) times {@code (r, g, b)}; at the cell's edge it fades back into the plain clouds round it. Vanilla's
 * rain is {@code (0.6, 0.6, 0.6)} at 0.95, its thunderstorm about {@code (0.12, 0.12, 0.12)} at 0.95 (vanilla
 * darkens clouds by rain, then by thunder on top: a white cloud ends at 0.15 in a full storm).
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
        return grey(Mth.lerp(Math.min(1.0F, dark - 1.0F), 0.6F, 0.12F), 0.95F);
    }
}
