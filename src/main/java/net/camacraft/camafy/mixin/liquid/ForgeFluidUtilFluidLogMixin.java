package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.fluids.FluidUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Forge's {@code FluidUtil.tryPlaceFluid} (pipes, tanks and modded buckets placing into the world) asks
 * the block too: a loggable liquid may go into an empty waterloggable block. The fill itself is
 * {@code BlockWrapper.LiquidContainerBlockWrapper} ({@link ForgeLiquidContainerWrapperFluidLogMixin}).
 */
@Mixin(value = FluidUtil.class, remap = false, priority = 900)
public abstract class ForgeFluidUtilFluidLogMixin {
    @Redirect(method = "tryPlaceFluid(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/core/BlockPos;Lnet/minecraftforge/fluids/capability/IFluidHandler;Lnet/minecraftforge/fluids/FluidStack;)Z",
            at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;canPlaceLiquid(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/Fluid;)Z"), require = 0)
    private static boolean camafy$canPlace(LiquidBlockContainer container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        Boolean answer = FluidLogging.canPlaceHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.canPlaceLiquid(level, pos, state, fluid);
    }
}
