package net.camacraft.camafy.mixin.client.particlerain;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Particle Rain 4.0's heavy rain and heavy snow sprites start transparent (0.1.105; switch
 * {@code -Dcamafy.particleRainSpriteMemory=false}). The mod builds {@code heavy_rain_0..3} and {@code heavy_snow_0..3},
 * the sprites of the drops and flakes it adds in a thunderstorm, in {@code TextureUtil.mergeSpritesFromSheet}: an image
 * allocated without being cleared, into which it copies only the pixels of four sheet sprites that are more opaque than
 * a pixel it compares with. Every pixel it does not copy keeps whatever that memory held before, and after a resource
 * reload (F3+T, a resource pack switched, the pack's own second load) that is often the pixels of an image the reload has
 * just freed: the flakes of a winter thunderstorm came out as large quads carrying patches of block textures (tile
 * sheets of connected textures) with the snow drawn over them, until the storm ended and the mod stopped making them.
 * Which memory the image gets is the allocator's choice, so it happened in some sessions and not in others. The image is
 * asked for cleared here (the constructor's {@code calloc} argument), so what is not copied is transparent, as it is
 * whenever the memory happens to be fresh. Plain Mixin, by name ({@code @Pseudo}), client only, applied only with
 * Particle Rain 4.0 ({@code CamafyMixinPlugin}). Harness {@code snow_atlas}.
 */
@Pseudo
@Mixin(targets = "pigcart.particlerain.TextureUtil", remap = false)
public abstract class ParticleRainSpriteMemoryMixin {

    @ModifyArg(method = "mergeSpritesFromSheet",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/NativeImage;<init>(IIZ)V", remap = false),
            index = 2, remap = false, require = 0)
    private static boolean camafy$startTransparent(boolean calloc) {
        return true;
    }
}
