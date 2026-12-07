package net.camacraft.camafy.mixin.client.distanthorizons;

import net.camacraft.camafy.client.season.dh.DhLodBlockColors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Horizons 3.3's and 3.4's shortcut for a tinted block's colour: {@code tryGetBlockTint(DhBlockPosMutable)} answers the
 * biome resolver's raw colour cached for the block and biome, and only when there is none yet does DH ask
 * {@code BlockColors}, the way vanilla's chunks are coloured. Answering "none" (-1) here sends every LOD point through
 * {@code BlockColors}, so what mods wrap round a block's colour (Quark's Greener Grass) reaches the LODs too; the
 * resolver's colour inside is still DH's cached one ({@link DhLodBlockColors}). By name ({@code @Pseudo}): the Forge
 * half of DH's jar; applied only with DH 3.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.block.AbstractDhTintGetter_forge", remap = false)
public abstract class DhTintFastPathMixin {
    @Inject(method = "tryGetBlockTint(Lcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPosMutable;)I",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$throughBlockColors(CallbackInfoReturnable<Integer> cir) {
        if (!DhLodBlockColors.on()) return;
        DhLodBlockColors.counted();
        cir.setReturnValue(-1);
    }
}
