package net.camacraft.camafy.mixin.aether;

import net.camacraft.camafy.compat.aether.AetherSavedHealth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Aether puts its saved health back on a living player only (0.1.124, patch {@code aether_dead_revival}; the cause
 * and the repair are in {@link AetherSavedHealth}): the head of {@code AetherPlayerCapability.handleSavedHealth}, run
 * every tick for every player. Plain Mixin, by name ({@code @Pseudo}), the Aether 1.20.1-1.5.2 and later only (gated
 * in {@code CamafyMixinPlugin}); {@code require = 0}, so a build without the method leaves it out.
 */
@Pseudo
@Mixin(targets = "com.aetherteam.aether.capability.player.AetherPlayerCapability", remap = false)
public abstract class AetherPlayerCapabilitySavedHealthMixin {
    @Inject(method = "handleSavedHealth()V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$deadStayDead(CallbackInfo ci) {
        if (AetherSavedHealth.holdForDead(this)) ci.cancel();
    }
}
