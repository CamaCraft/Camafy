package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.liquid.logging.FluidLogView;
import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla's chunk meshing reads liquids from a region of copied chunks by block state; a fluid-logged
 * block there answers its own liquid, so its neighbours' surfaces and faces join it.
 */
@Mixin(RenderChunkRegion.class)
public abstract class RenderChunkRegionFluidLogMixin implements FluidLogView {
    @Shadow
    @Final
    protected Level level;

    @Override
    public Level camafy$level() {
        return level;
    }

    @Inject(method = "getFluidState", at = @At("RETURN"), cancellable = true)
    private void camafy$loggedFluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        FluidState base = cir.getReturnValue();
        FluidState logged = FluidLogging.substituteAt(level, pos, base);
        if (logged != base) cir.setReturnValue(logged);
    }
}
