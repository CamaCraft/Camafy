package net.camacraft.camafy.mixin.client.embeddium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.camacraft.camafy.liquid.logging.FluidLogView;
import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Embeddium's chunk meshing reads liquids from its {@code WorldSlice} (copied block states, so
 * {@code getFluidState} says water for a fluid-logged block): the slice answers the block's own liquid.
 * Applied only with Embeddium installed ({@code CamafyMixinPlugin}); written against Embeddium 0.3.31 in
 * production names ({@code m_6425_} is {@code getFluidState}), and harmless if a later Embeddium moves it.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.world.WorldSlice", remap = false)
public abstract class EmbeddiumWorldSliceFluidLogMixin implements FluidLogView {
    @Shadow
    @Final
    public ClientLevel world;

    @Override
    public Level camafy$level() {
        return world;
    }

    @ModifyReturnValue(method = "m_6425_", at = @At("RETURN"), require = 0)
    private FluidState camafy$loggedFluid(FluidState original, @Local(argsOnly = true) BlockPos pos) {
        return FluidLogging.substituteAt(world, pos, original);
    }
}
