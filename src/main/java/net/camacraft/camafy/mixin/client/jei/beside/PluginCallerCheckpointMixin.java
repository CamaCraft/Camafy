package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** JEI's start can stand still for the game between two mods' plugins. */
@Pseudo
@Mixin(targets = "mezz.jei.library.load.PluginCaller", remap = false)
public abstract class PluginCallerCheckpointMixin {
    @Inject(method = "callOnPlugins", at = @At(value = "INVOKE", target = "Lmezz/jei/library/load/PluginCallerTimer;end()V", shift = At.Shift.AFTER), remap = false, require = 0)
    private static void camafy$checkpoint(CallbackInfo ci) {
        JeiBeside.checkpoint();
    }
}
