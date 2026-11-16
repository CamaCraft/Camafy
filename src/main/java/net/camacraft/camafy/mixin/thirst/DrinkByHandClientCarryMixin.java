package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.carryon.CarryOn;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code thirst_carry_on} (0.1.111), the client half: a player carrying something with Carry On doesn't try to
 * drink water by hand, so no drinking sound plays and nothing is sent (the server half,
 * {@code DrinkByHandMessageCarryMixin}, refuses it anyway). Thirst Was Taken 1.4's
 * {@code DrinkByHandClient.drinkByHand()} runs for every right-click on a block or on air.
 */
@Pseudo
@Mixin(targets = "dev.ghen.thirst.content.thirst.DrinkByHandClient", remap = false)
public abstract class DrinkByHandClientCarryMixin {

    @Inject(method = "drinkByHand", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$notWhileCarrying(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && CarryOn.isCarrying(mc.player)) ci.cancel();
    }
}
