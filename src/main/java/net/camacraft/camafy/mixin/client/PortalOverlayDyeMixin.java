package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.portal.DyedPortalsClient;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Patch {@code dyed_portals} (0.1.133): the swirl the game draws over the screen while the player stands in a nether
 * portal ({@code Gui.renderPortalOverlay}: the portal's particle sprite stretched over the screen at the player's
 * portal time) is drawn with the dye's copy of the portal texture while that portal is dyed, and keeps that colour
 * while it fades after the player steps out ({@link DyedPortalsClient#overlaySprite}). A {@code @ModifyArg} on the
 * sprite handed to the blit, so it stacks with any other mod's change of the same call; the mods that cancel the
 * method at its head for portals of their own (Structure Gel, Vivecraft in VR) still do.
 */
@Mixin(Gui.class)
public abstract class PortalOverlayDyeMixin {
    @ModifyArg(method = "renderPortalOverlay(Lnet/minecraft/client/gui/GuiGraphics;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(IIIIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"),
            index = 5)
    private TextureAtlasSprite camafy$dyedPortalOverlay(TextureAtlasSprite sprite) {
        return DyedPortalsClient.overlaySprite(sprite);
    }
}
