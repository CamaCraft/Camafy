package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Vanilla's liquid renderer reads each neighbour's liquid from its block state right after fetching it
 * ({@code level.getBlockState(p).getFluidState()}); for a fluid-logged neighbour that is water. Each such
 * read answers the neighbour's own liquid instead (the block-state read notes the position and getter,
 * per thread: meshing runs on worker threads), so a liquid and a block logged with it share one surface
 * and no face is drawn between them. Without Embeddium only.
 */
@Mixin(value = LiquidBlockRenderer.class, priority = 900)
public abstract class LiquidBlockRendererFluidLogMixin {
    @Unique
    private static final ThreadLocal<Object[]> camafy$last = ThreadLocal.withInitial(() -> new Object[2]);

    @Redirect(method = {
            "tesselate",
            "getHeight(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/core/BlockPos;)F",
            "getHeight(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)F"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/BlockAndTintGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"),
            require = 0)
    private BlockState camafy$notePos(BlockAndTintGetter level, BlockPos pos) {
        Object[] last = camafy$last.get();
        last[0] = level;
        last[1] = pos;
        return level.getBlockState(pos);
    }

    @Redirect(method = {
            "tesselate",
            "getHeight(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/core/BlockPos;)F",
            "getHeight(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/world/level/material/Fluid;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)F"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getFluidState()Lnet/minecraft/world/level/material/FluidState;"),
            require = 0)
    private FluidState camafy$neighbourLiquid(BlockState state) {
        FluidState base = state.getFluidState();
        Object[] last = camafy$last.get();
        if (base.isEmpty() || !(last[0] instanceof BlockAndTintGetter level) || !(last[1] instanceof BlockPos pos)) return base;
        return FluidLogging.substituteAt(level, pos, base);
    }
}
