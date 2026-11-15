package net.camacraft.camafy.mixin.veinmining;

import net.camacraft.camafy.compat.matchswitches.MatchSwitches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vein Mining breaks no further blocks for a player a host refuses it ({@code veinmining:vein_mine},
 * {@link MatchSwitches}): Vein Mining 1.5's {@code VeinMiningLogic.veinMine} runs after a block the player broke. Plain
 * Mixin, by name ({@code @Pseudo}), optional; applied only with Vein Mining and not with
 * {@code -Dcamafy.veinMiningRules=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.illusivesoulworks.veinmining.common.veinmining.logic.VeinMiningLogic", remap = false)
public abstract class VeinMiningLogicMatchMixin {

    @Inject(method = "veinMine", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$refused(ServerPlayer player, BlockPos pos, BlockState state, CallbackInfo ci) {
        if (MatchSwitches.refused(player, MatchSwitches.VEIN_MINE)) ci.cancel();
    }
}
