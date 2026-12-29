package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.sound.AudioEffects;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Camafy's audio effects write their gains to each playing source from the engine's own tick, right
 * after the engine (and everything else injected into this loop: VS Genesis 0.7.3 resets every
 * source's direct filter here every tick) has looked at that source, so a muffled source is never
 * left unmuffled for part of a tick. The call wrapped is the engine's own check that the sound is
 * still playing.
 */
@Mixin(value = SoundEngine.class, priority = 900)
public abstract class SoundEngineTickMixin {
    @Redirect(method = "tickNonPaused", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;isStopped()Z"), require = 0)
    private boolean camafy$reassertAudioEffects(ChannelAccess.ChannelHandle handle) {
        boolean stopped = handle.isStopped();
        if (!stopped) AudioEffects.onEngineTick(handle);
        return stopped;
    }
}
