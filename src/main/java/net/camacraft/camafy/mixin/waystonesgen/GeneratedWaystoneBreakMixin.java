package net.camacraft.camafy.mixin.waystonesgen;

import net.camacraft.camafy.compat.waystones.GeneratedWaystones;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code generated_waystones} ({@link GeneratedWaystones}): Waystones 14.1's
 * {@code PlayerWaystoneManager.mayBreakWaystone(Player, BlockGetter, BlockPos)} answers no for a waystone a structure
 * placed and nobody owns, as it does for one it generated itself. Plain Mixin, by name ({@code @Pseudo}), only a yes is
 * turned into a no; applied only with Waystones and not with {@code -Dcamafy.generatedWaystones=false}
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "net.blay09.mods.waystones.core.PlayerWaystoneManager", remap = false)
public abstract class GeneratedWaystoneBreakMixin {

    @Inject(method = "mayBreakWaystone(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void camafy$generatedByAStructure(Player player, BlockGetter level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && GeneratedWaystones.refuse(player, level, pos)) cir.setReturnValue(false);
    }
}
