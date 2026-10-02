package net.camacraft.camafy.mixin.client.embeddium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Embeddium's fluid renderer reads a neighbour's liquid height from the neighbour's block state; it
 * asks the slice by position instead (which answers a fluid-logged block's own liquid,
 * {@link EmbeddiumWorldSliceFluidLogMixin}), so a liquid and the blocks logged with it share one surface.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.FluidRenderer", remap = false)
public abstract class EmbeddiumFluidRendererFluidLogMixin {
    @WrapOperation(method = "fluidHeight", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;m_60819_()Lnet/minecraft/world/level/material/FluidState;"),
            require = 0)
    private FluidState camafy$neighbourLiquid(BlockState state, Operation<FluidState> original,
                                             @Local(argsOnly = true) BlockAndTintGetter world, @Local(argsOnly = true) BlockPos pos) {
        FluidState base = original.call(state);
        return base.isEmpty() ? base : world.getFluidState(pos);
    }
}
