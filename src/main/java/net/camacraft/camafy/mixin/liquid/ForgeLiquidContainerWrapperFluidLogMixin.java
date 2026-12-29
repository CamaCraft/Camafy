package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.fluids.capability.wrappers.BlockWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Forge's fluid handler for a waterloggable block in the world fills it with a loggable liquid too. */
@Mixin(value = BlockWrapper.LiquidContainerBlockWrapper.class, remap = false, priority = 900)
public abstract class ForgeLiquidContainerWrapperFluidLogMixin {
    @Redirect(method = "fill", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;canPlaceLiquid(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/Fluid;)Z"), require = 0)
    private boolean camafy$canFill(LiquidBlockContainer container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        Boolean answer = FluidLogging.canPlaceHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.canPlaceLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "fill", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;placeLiquid(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)Z"), require = 0)
    private boolean camafy$fill(LiquidBlockContainer container, LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        Boolean answer = FluidLogging.placeHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.placeLiquid(level, pos, state, fluid);
    }
}
