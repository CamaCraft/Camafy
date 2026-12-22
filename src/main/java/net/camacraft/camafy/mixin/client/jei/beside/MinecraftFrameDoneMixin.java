package net.camacraft.camafy.mixin.client.jei.beside;

import net.camacraft.camafy.client.compat.jei.start.JeiBeside;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The end of a frame, once it is shown: JEI's start gets its turn. */
@Mixin(Minecraft.class)
public abstract class MinecraftFrameDoneMixin {
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V", shift = At.Shift.AFTER), require = 0)
    private void camafy$jeisTurn(boolean renderLevel, CallbackInfo ci) {
        JeiBeside.frameDone((Minecraft) (Object) this);
    }
}
