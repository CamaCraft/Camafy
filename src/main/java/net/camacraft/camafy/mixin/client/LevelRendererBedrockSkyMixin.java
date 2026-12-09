package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.weather.BedrockFog;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The bedrock fog's sky (patch {@code bedrock_fog}, 0.1.151): once the fog near the bottom of the world has closed in whole
 * the sky is not drawn, as the game leaves it undrawn under blindness and darkness, by answering its own question for that
 * ({@code doesMobEffectBlockSky}, asked only by {@code renderSky} after the sky's fog is set). The frame keeps the clear
 * colour, the fog's colour, behind everything: Embeddium skips the chunks past a fog's end, and the bright sky showed
 * through a large cave's ceiling there. Only ever answers yes; the game's own answer stands otherwise.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererBedrockSkyMixin {
    @Inject(method = "doesMobEffectBlockSky", at = @At("HEAD"), cancellable = true)
    private void camafy$bedrockFogHidesSky(Camera camera, CallbackInfoReturnable<Boolean> cir) {
        if (BedrockFog.hidesSky()) cir.setReturnValue(true);
    }
}
