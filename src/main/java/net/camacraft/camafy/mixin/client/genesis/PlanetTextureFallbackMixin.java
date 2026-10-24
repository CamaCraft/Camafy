package net.camacraft.camafy.mixin.client.genesis;

import net.camacraft.camafy.client.genesis.PlanetTextures;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * VS Genesis 0.7's planet renderer: a planet whose picture doesn't exist (a world made while the server ran) is drawn
 * with Earth's or the moon's ({@link PlanetTextures}, {@code genesis.planetTextureFallback}). Only the picture
 * {@code renderPlanetAt} builds from the body's id ({@code genesis:planets/<namespace>/<path>}) is swapped, as it is
 * stored: the body keeps its own id for everything else that looks at the call. Until 0.1.49 the id itself was swapped
 * at the head, and Space Events, which takes the bodies Genesis draws for its eclipse moon but never the planet under the
 * watcher, read the ground of a Multiworld planet as Earth: a solar eclipse there laid a 41-degree cube over the sun (the
 * owner in camacraft:test, 2026-10-23). Plain Mixin, by name ({@code @Pseudo}), optional, applied only with Genesis 0.7.x
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.space.renderer.PlanetRenderer", remap = false)
public abstract class PlanetTextureFallbackMixin {

    /** The texture location, the method's second ResourceLocation local (the first is the body id argument). */
    @ModifyVariable(method = "renderPlanetAt", at = @At(value = "STORE", ordinal = 0), ordinal = 1, remap = false, require = 0)
    private ResourceLocation camafy$pictureFor(ResourceLocation texture) {
        return PlanetTextures.textureFor(texture);
    }
}
