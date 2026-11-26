package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.render.PanoramaFov;
import net.minecraft.client.renderer.CubeMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The game's panorama cube keeps its 16:9 width on a wider window (patch {@code panorama_wide_fov}, 0.1.130;
 * {@link PanoramaFov}): the vertical field of view {@code CubeMap.render} gives {@code Matrix4f.setPerspective} is
 * narrowed when the window is wider than 16:9. This is the cube of the game's own title screen and of every screen
 * Panorama Screens puts the panorama behind (its renderer draws through this method). A {@code @ModifyArg}, so another
 * mod's change of the same call still applies. Plain Mixin, client only.
 */
@Mixin(CubeMap.class)
public abstract class CubeMapWideFovMixin {

    @ModifyArg(method = "render(Lnet/minecraft/client/Minecraft;FFF)V",
            at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;setPerspective(FFFF)Lorg/joml/Matrix4f;", remap = false),
            index = 0)
    private float camafy$sixteenByNineWidth(float fovy, float aspect, float near, float far) {
        return PanoramaFov.limitedFovy(fovy, aspect);
    }
}
