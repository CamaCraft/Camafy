package net.camacraft.camafy.mixin.client.jei.start;

import net.camacraft.camafy.client.compat.jei.start.JeiStartScope;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What JEI shares while it starts ({@link JeiStartScope}) begins and ends with its start. */
@Pseudo
@Mixin(targets = "mezz.jei.library.startup.JeiStarter", remap = false)
public abstract class JeiStarterScopeMixin {
    /** Where a start begins for good: not the call that hands it to {@code JeiBeside}, nor one JEI turns down. */
    @Inject(method = "start()V", at = @At(value = "INVOKE", target = "Lmezz/jei/common/util/RegistryUtil;setRegistryAccess(Lnet/minecraft/core/RegistryAccess;)V"), remap = false, require = 0)
    private void camafy$begin(CallbackInfo ci) {
        JeiStartScope.begin();
    }

    @Inject(method = "start()V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$end(CallbackInfo ci) {
        JeiStartScope.end();
    }
}
