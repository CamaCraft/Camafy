package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** JEI's screens are made: the rest of its start is one piece ({@link JeiBeside#hold}). */
@Pseudo
@Mixin(targets = "mezz.jei.gui.startup.JeiGuiStarter", remap = false)
public abstract class JeiGuiStarterHoldMixin {
    @Inject(method = "start", at = @At("RETURN"), remap = false)
    private static void camafy$hold(CallbackInfoReturnable<?> cir) {
        JeiBeside.hold();
    }
}
