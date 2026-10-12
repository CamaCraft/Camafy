package net.camacraft.camafy.mixin.vmod;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * VMod 1.9's schematic preview (the toolgun's Schem mode) draws its blocks with its own render type,
 * {@code schematic_block}, whose state has a shader, blending, the lightmap and the overlay but no texture. Its shader
 * samples {@code Sampler0}, so the blocks took whatever texture the render type drawn just before them had left in
 * shader slot 0 (the owner: "rendered as either completely black or completely lavender"). Here the type gets the block
 * atlas when VMod builds it, as vanilla's block types have ({@code vmod.schematicPreviewAtlas} in camafy-client.toml).
 * The builder is VMod's Kotlin lambda {@code RenderTypes.schematicBlock$lambda$2}; a VMod without it skips this.
 * By name ({@code @Pseudo}) and plain Mixin; applied only with VMod 1.9 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.spaceeye.vmod.rendering.RenderTypes", remap = false)
public abstract class VModSchematicPreviewAtlasMixin {
    @Inject(method = "schematicBlock$lambda$2", at = @At("HEAD"), require = 0, remap = false)
    private static void camafy$blockAtlas(RenderType.CompositeState.CompositeStateBuilder builder,
                                          CallbackInfoReturnable<RenderType.CompositeState> cir) {
        if (!CamafyClientConfig.vmodSchematicPreviewAtlas()) return;
        builder.setTextureState(new RenderStateShard.TextureStateShard(TextureAtlas.LOCATION_BLOCKS, false, true));
    }
}
