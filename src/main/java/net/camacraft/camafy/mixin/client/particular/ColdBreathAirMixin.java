package net.camacraft.camafy.mixin.client.particular;

import net.camacraft.camafy.client.compat.particular.BreathNeedsAir;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Particular's cold breath needs air ({@link BreathNeedsAir}). By name, optional. */
@Pseudo
@Mixin(targets = "com.leclowndu93150.particular.utils.ColdBreath", remap = false)
public abstract class ColdBreathAirMixin {
    @Inject(method = "breathes", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$needsAir(LivingEntity living, CallbackInfoReturnable<Boolean> cir) {
        if (BreathNeedsAir.hidden(living)) cir.setReturnValue(false);
    }
}
