package net.camacraft.camafy.mixin.client.fancymenu;

import net.camacraft.camafy.client.render.PanoramaFov;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * FancyMenu's panorama keeps its 16:9 width on a wider window (patch {@code panorama_wide_fov}, 0.1.130;
 * {@link PanoramaFov}). FancyMenu draws a menu's panorama background (the main pack's title screen) with a cube of its
 * own, {@code LocalTexturePanoramaRenderer}, whose {@code _render} (the whole screen) and {@code renderPanoramaCube} (an
 * element's area) give {@code Matrix4f.setPerspective} the panorama's {@code fov} setting as the vertical field of view
 * and the window's or area's shape as the aspect: at 3440 by 1440 with the main pack's {@code fov} 90 that is 135
 * degrees across. The vertical field of view is narrowed when the shape is wider than 16:9. Plain Mixin, by name
 * ({@code @Pseudo}), FancyMenu 3.9 to 3.11 only ({@code CamafyMixinPlugin}); a changed renderer leaves it out quietly.
 */
@Pseudo
@Mixin(targets = "de.keksuccino.fancymenu.customization.panorama.LocalTexturePanoramaRenderer", remap = false)
public abstract class FancyMenuPanoramaWideFovMixin {

    @ModifyArg(method = {"_render(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/Minecraft;F)V",
            "renderPanoramaCube(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/Minecraft;FII)V"},
            at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;setPerspective(FFFF)Lorg/joml/Matrix4f;", remap = false),
            index = 0, remap = false, require = 0)
    private float camafy$sixteenByNineWidth(float fovy, float aspect, float near, float far) {
        return PanoramaFov.limitedFovy(fovy, aspect);
    }
}
