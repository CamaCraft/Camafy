package net.camacraft.camafy.mixin.client.embeddium;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Embeddium's meshing task takes each block's liquid from its block state ({@code m_60819_} is
 * {@code getFluidState}), water for a fluid-logged block; it draws the block's own liquid instead. Its
 * block position is the task's first mutable position. Embeddium only, production names (0.3.31).
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.tasks.ChunkBuilderMeshingTask", remap = false)
public abstract class EmbeddiumMeshingFluidLogMixin {
    @WrapOperation(method = "execute", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;m_60819_()Lnet/minecraft/world/level/material/FluidState;"),
            require = 0)
    private FluidState camafy$loggedFluid(BlockState state, Operation<FluidState> original, @Local(ordinal = 0) BlockPos.MutableBlockPos pos) {
        FluidState base = original.call(state);
        if (base.isEmpty()) return base;
        var level = Minecraft.getInstance().level;
        return level == null ? base : FluidLogging.substituteAt(level, pos, base);
    }
}
