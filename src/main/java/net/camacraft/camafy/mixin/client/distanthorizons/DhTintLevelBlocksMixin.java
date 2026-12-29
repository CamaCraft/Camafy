package net.camacraft.camafy.mixin.client.distanthorizons;

import net.camacraft.camafy.client.season.dh.DhTintBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Horizons 3.4's second stand-in level for a LOD block's colour passes every question to the client's real
 * level, from a worker thread: a block read there while the client thread changes the chunk can throw, and DH then
 * leaves that block state untinted for the rest of the session. A block or a fluid asked of it comes from the LOD data
 * being coloured instead (patch {@code dh_tint_blocks}, {@link DhTintBlocks}); what else a colour asks still goes to
 * the level. By name ({@code @Pseudo}); applied only with DH 3.4 and 3.5 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.block.TintGetterOverride_forge", remap = false)
public abstract class DhTintLevelBlocksMixin {
    @Inject(method = "m_8055_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$blockFromLodData(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        BlockState state = DhTintBlocks.stateAt(this, pos);
        if (state != null) cir.setReturnValue(state);
    }

    @Inject(method = "m_6425_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$fluidFromLodData(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        BlockState state = DhTintBlocks.stateAt(this, pos);
        if (state != null) cir.setReturnValue(state.getFluidState());
    }
}
