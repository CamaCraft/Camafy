package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.MinecartSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.20.3's minecart sound falls silent while the game doesn't run normally (its standing-still branch: no pitch, no volume). @since 0.1.57 */
@Mixin(MinecartSoundInstance.class)
public abstract class MinecartSoundFreezeMixin extends AbstractTickableSoundInstance {
    protected MinecartSoundFreezeMixin(SoundEvent sound, SoundSource source, RandomSource random) {
        super(sound, source, random);
    }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenMinecartSound(CallbackInfo ci) {
        if (ClientTickRates.runsNormally()) return;
        pitch = 0.0F;
        volume = 0.0F;
        ci.cancel();
    }
}
