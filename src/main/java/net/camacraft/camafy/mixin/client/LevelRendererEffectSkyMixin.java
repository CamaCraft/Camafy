package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.client.render.EffectSky;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code effect_sky_hidden} ({@link EffectSky}): under blindness and darkness the sky pass sets the sky's fog and
 * returns before Forge offers the sky to the dimension's own renderer, which is what the game does for its own skies.
 *
 * <p>Priority 500, so this head injection comes before the other mods' (and Camafy's weather) head and return hooks on
 * {@code renderSky}: when it returns, none of them has begun anything that its return hook would have ended. No coremod
 * touches {@code renderSky} in the main pack (2026-12-16).</p>
 */
@Mixin(value = LevelRenderer.class, priority = 500)
public abstract class LevelRendererEffectSkyMixin {
    @Inject(method = "renderSky", at = @At("HEAD"), cancellable = true)
    private void camafy$effectHidesTheSky(PoseStack poseStack, Matrix4f projection, float partialTick, Camera camera,
                                          boolean foggy, Runnable skyFogSetup, CallbackInfo ci) {
        if (EffectSky.hidesSky(camera)) {
            skyFogSetup.run();
            ci.cancel();
        }
    }
}
