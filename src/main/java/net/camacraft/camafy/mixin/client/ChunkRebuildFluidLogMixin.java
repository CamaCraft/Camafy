package net.camacraft.camafy.mixin.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Vanilla's chunk meshing takes each block's liquid from its block state, which says water for a
 * fluid-logged block; the liquid it draws is the one the region answers at that position (the
 * block's own: textures, tint, surface). An argument change, so other mods' hooks on the same call
 * (Oculus's) still find it. Without Embeddium only; Embeddium meshes chunks itself.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.ChunkRenderDispatcher$RenderChunk$RebuildTask")
public abstract class ChunkRebuildFluidLogMixin {
    @ModifyArg(method = "compile", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"),
            index = 4)
    private FluidState camafy$loggedFluid(BlockPos pos, BlockAndTintGetter region, VertexConsumer buffer, BlockState state, FluidState fluid) {
        return region.getFluidState(pos);
    }
}
