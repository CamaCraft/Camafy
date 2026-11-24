package net.camacraft.camafy.mixin.cataclysm;

import net.camacraft.camafy.compat.cataclysm.DartTraps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * L_Ender's Cataclysm's poison dart trap holds fire in a chunk whose entities don't tick (0.1.118, patch
 * {@code cataclysm_dart_traps}; the cause and the repair are in {@link DartTraps}): the head of {@code tickGustmaker},
 * which both the block's scheduled tick and a neighbour change reach. Plain Mixin, by name ({@code @Pseudo}), Cataclysm 3
 * only (gated in {@code CamafyMixinPlugin}); {@code require = 0}, so a build without the method leaves it out.
 */
@Pseudo
@Mixin(targets = "com.github.L_Ender.cataclysm.blocks.Sandstone_Poison_Dart_Trap", remap = false)
public abstract class SandstonePoisonDartTrapMixin {
    @Inject(method = "tickGustmaker", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$holdFireWhereDartsCannotFly(BlockState state, Level level, BlockPos pos, boolean scheduled, CallbackInfo ci) {
        if (DartTraps.holdFire(state, level, pos)) ci.cancel();
    }
}
