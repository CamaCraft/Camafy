package net.camacraft.camafy.mixin.client.flerovium;

import net.camacraft.camafy.client.compat.flerovium.SpearIcons;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Flerovium's fast item draw stands down for a spear whose icon Backported Spears draws ({@link SpearIcons}, 0.1.107):
 * it drew the long in-hand spear under the icon. By name, as Flerovium 1.2.19 has it; nothing happens if the method
 * isn't found ({@code require = 0}), and the plugin applies this only with Flerovium 1.2 and Backported Spears 1.4.
 */
@Pseudo
@Mixin(targets = "com.moepus.flerovium.functions.FastSimpleBakedModelRenderer", remap = false)
public abstract class FleroviumFastItemMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private static void camafy$spearIconOnly(CallbackInfo ci) {
        if (SpearIcons.standDown()) ci.cancel();
    }
}
