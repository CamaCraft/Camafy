package net.camacraft.camafy.mixin.client.jei.start;

import net.camacraft.camafy.client.compat.jei.start.JeiGrindstone;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.GrindstoneMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only ever the menu JEI made for itself, between its two slots and the result JEI asks for ({@link JeiGrindstone}). */
@Mixin(GrindstoneMenu.class)
public abstract class GrindstoneMenuFillingMixin {
    @Inject(method = "slotsChanged", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$notYet(Container container, CallbackInfo ci) {
        if (JeiGrindstone.isFilling(this)) ci.cancel();
    }
}
