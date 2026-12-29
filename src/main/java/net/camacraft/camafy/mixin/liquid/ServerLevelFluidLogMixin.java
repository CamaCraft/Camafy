package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Vanilla's waterloggable blocks schedule water's tick for whatever they hold; a scheduled tick only
 * runs if the fluid there is exactly that fluid. For a fluid-logged block the tick runs the liquid it
 * really holds, so the liquid flows out of it like water out of a waterlogged block.
 */
@Mixin(value = ServerLevel.class, priority = 900)
public abstract class ServerLevelFluidLogMixin {
    @Redirect(method = "tickFluid", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/material/FluidState;is(Lnet/minecraft/world/level/material/Fluid;)Z"), require = 0)
    private boolean camafy$tickLogged(FluidState state, Fluid scheduled, BlockPos pos, Fluid fluid) {
        return state.is(scheduled) || FluidLogging.ticksAsLogged((ServerLevel) (Object) this, pos, state, scheduled);
    }
}
