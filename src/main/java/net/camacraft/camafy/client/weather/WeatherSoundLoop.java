package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.util.anim.Approach;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

/** One weather type's ambient loop, following a target loudness smoothly. */
final class WeatherSoundLoop extends AbstractTickableSoundInstance {
    private final float baseVolume;
    private float target, current;
    private int silentTicks;

    WeatherSoundLoop(AmbientSound sound) {
        super(sound.sound(), SoundSource.WEATHER, SoundInstance.createUnseededRandom());
        this.baseVolume = sound.volume();
        this.looping = true;
        this.delay = 0;
        this.relative = true;
        this.attenuation = SoundInstance.Attenuation.NONE;
        this.pitch = sound.pitch();
        this.volume = 0.0001F;
    }

    void setTarget(float target) {
        this.target = target;
    }

    @Override
    public void tick() {
        current = Approach.moveTowards(current, target, 0.025F);
        volume = Math.max(0.0001F, current * baseVolume);
        if (current <= 0.001F && target <= 0.0F) {
            if (++silentTicks > 20) stop();
        } else {
            silentTicks = 0;
        }
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    void end() {
        stop();
    }
}
