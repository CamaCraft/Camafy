package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 1.20.3's {@code GameRenderer.render}: the HUD draws at partial tick 1 while the game doesn't run normally. (The
 * camera on a frozen entity is {@link CameraTickRateMixin}.) The argument is found by its type: with an index the hook
 * fails where another mod has wrapped the call, which then has the HUD itself as its first argument.
 *
 * @since 0.1.57
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererTickRateMixin {
    @ModifyArg(method = "render(FJZ)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;render(Lnet/minecraft/client/gui/GuiGraphics;F)V"), require = 0)
    private float camafy$frozenHudPartialTick(float partialTick) {
        return ClientTickRates.runsNormally() ? partialTick : 1.0F;
    }
}
