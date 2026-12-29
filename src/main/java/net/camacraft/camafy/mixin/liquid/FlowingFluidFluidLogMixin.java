package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Flow and fluid-logging. A liquid's source spreading (or forming) next to an empty waterloggable block
 * fills it as water's does ({@code canHoldFluid} and {@code spreadTo} ask the block, whose vanilla
 * answer only takes water). And a liquid working out its new level reads its neighbours' liquid by
 * position ({@code getNewLiquid} reads each neighbour's block state, which says water for a
 * fluid-logged block), so water beside a slab of another liquid doesn't take it for a water source:
 * each neighbour's block-state read notes its position, and the liquid read right after it asks the
 * level there. Plain Mixin, no MixinExtras (mods building on Camafy run these in their dev runs).
 */
@Mixin(value = FlowingFluid.class, priority = 900)
public abstract class FlowingFluidFluidLogMixin {
    @Unique
    private static final ThreadLocal<BlockPos> camafy$lastPos = new ThreadLocal<>();

    @Redirect(method = "canHoldFluid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;canPlaceLiquid(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/Fluid;)Z"), require = 0)
    private boolean camafy$canHold(LiquidBlockContainer container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        Boolean answer = FluidLogging.canPlaceHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.canPlaceLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "spreadTo", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;placeLiquid(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)Z"), require = 0)
    private boolean camafy$spreadInto(LiquidBlockContainer container, LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        Boolean answer = FluidLogging.placeHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.placeLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"), require = 0)
    private BlockState camafy$notePos(Level level, BlockPos pos) {
        // nothing to note until some chunk holds a record (FluidLogging.anyRecords): the per-neighbour
        // ThreadLocal write was itself ~1% of the server thread in a woken sea of water
        if (FluidLogging.anyRecords()) camafy$lastPos.set(pos);
        return level.getBlockState(pos);
    }

    @Redirect(method = "getNewLiquid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getFluidState()Lnet/minecraft/world/level/material/FluidState;"), require = 0)
    private FluidState camafy$neighbourLiquid(BlockState state, Level level, BlockPos at, BlockState atState) {
        FluidState base = state.getFluidState();
        if (!FluidLogging.anyRecords()) return base;
        BlockPos pos = camafy$lastPos.get();
        return pos == null ? base : FluidLogging.substituteAt(level, pos, base);
    }
}
