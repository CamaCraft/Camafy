package net.camacraft.camafy.mixin.client.weather;

import net.camacraft.camafy.client.weather.FlashUnderClouds;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Patch {@code flash_under_clouds}: no sky flash for a camera over the clouds ({@link FlashUnderClouds}). Plain Mixin. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelFlashUnderCloudsMixin {
    @Inject(method = "getSkyFlashTime", at = @At("RETURN"), cancellable = true)
    private void camafy$underTheClouds(CallbackInfoReturnable<Integer> cir) {
        int flash = cir.getReturnValueI();
        if (flash > 0) cir.setReturnValue(FlashUnderClouds.seen((ClientLevel) (Object) this, flash));
    }
}
