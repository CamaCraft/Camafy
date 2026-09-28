package net.camacraft.camafy.client.weather;

import net.minecraft.sounds.SoundEvent;

/**
 * A weather type's ambient loop (wind howling, hail drumming, a distant storm). Camafy plays one
 * loop per type, not positioned (like vanilla's rain sounds), at {@code volume} × the type's
 * intensity at the camera. Outside the cells it still reaches {@code hearingRange} blocks past the
 * nearest edge, fading from half volume at the edge to silence. Under a roof it plays at half
 * volume. It fades in and out smoothly and follows the Weather volume slider.
 */
public record AmbientSound(SoundEvent sound, float volume, float pitch, double hearingRange) {
    public AmbientSound {
        if (volume < 0 || pitch <= 0 || hearingRange < 0) throw new IllegalArgumentException("volume >= 0, pitch > 0, hearingRange >= 0");
    }

    public static AmbientSound of(SoundEvent sound, float volume) {
        return new AmbientSound(sound, volume, 1.0F, 96.0);
    }
}
