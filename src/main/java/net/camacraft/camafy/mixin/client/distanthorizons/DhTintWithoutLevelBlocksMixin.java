package net.camacraft.camafy.mixin.client.distanthorizons;

import net.camacraft.camafy.client.season.dh.DhTintBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Distant Horizons 3.4's stand-in level for a LOD block's colour throws when the colour asks for a block, a fluid or a
 * block entity, and the block is then coloured through the client's real level from a worker thread. Here the block
 * and the fluid come from the LOD data being coloured and there is no block entity (patch {@code dh_tint_blocks},
 * {@link DhTintBlocks}). By name ({@code @Pseudo}): the Forge half of DH's jar, whose methods carry the game's SRG
 * names ({@code m_8055_} getBlockState, {@code m_6425_} getFluidState, {@code m_7702_} getBlockEntity); applied only
 * with DH 3.4 and 3.5 ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.block.TintWithoutLevelOverrider_forge", remap = false)
public abstract class DhTintWithoutLevelBlocksMixin {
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

    @Inject(method = "m_7702_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$noBlockEntityOnLods(BlockPos pos, CallbackInfoReturnable<BlockEntity> cir) {
        if (DhTintBlocks.on()) cir.setReturnValue(null);
    }
}
