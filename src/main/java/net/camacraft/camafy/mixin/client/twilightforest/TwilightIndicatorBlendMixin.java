package net.camacraft.camafy.mixin.client.twilightforest;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Twilight Forest's quest ram indicator puts the default blend function back when it is done (0.1.101; switch
 * {@code -Dcamafy.twilightIndicatorBlend=false}). The indicator ({@code TFOverlays.renderIndicator} in 4.3, a HUD
 * overlay registered above the crosshair) sets the crosshair's inverting blend function (one minus the destination
 * colour, one minus the source colour) every frame the camera is in first person, whether or not it draws anything,
 * and returns with it still set. Whatever the HUD draws after it with blending only switched on, not set, is then
 * drawn inverted against what lies under it: the status effect icons (vanilla's {@code Gui.renderEffects}, and Spiffy
 * HUD's vanilla-like effects element, which the main pack uses) came out washed into their frames, as if transparent.
 * With Gnetum the indicator is drawn straight to the screen before the cached HUD, so it reached every cached element
 * of the first pass. The vanilla crosshair ends with {@code RenderSystem.defaultBlendFunc()}; the indicator now does
 * too. Plain Mixin, by name ({@code @Pseudo}), client only, applied only with Twilight Forest 4.3
 * ({@code CamafyMixinPlugin}). Harness {@code hud_effects}.
 */
@Pseudo
@Mixin(targets = "twilightforest.client.renderer.TFOverlays", remap = false)
public abstract class TwilightIndicatorBlendMixin {

    @Inject(method = "renderIndicator(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Gui;Lnet/minecraft/world/entity/player/Player;II)V",
            at = @At("RETURN"), remap = false, require = 0)
    private static void camafy$defaultBlendAfter(Minecraft minecraft, GuiGraphics graphics, Gui gui, Player player, int width, int height, CallbackInfo ci) {
        RenderSystem.defaultBlendFunc();
    }
}
