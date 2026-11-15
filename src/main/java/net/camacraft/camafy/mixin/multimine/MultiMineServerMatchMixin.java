package net.camacraft.camafy.mixin.multimine;

import net.camacraft.camafy.compat.matchswitches.MatchSwitches;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Multimine takes no digging progress from a player a host refuses it ({@code multimine:mine}, {@link MatchSwitches}):
 * Multimine's server takes a client's progress on a block in {@code MultiMineServer.onClientSentPartialBlockPacket}.
 * The game's own digging goes on as without Multimine. Plain Mixin, by name ({@code @Pseudo}), optional; applied only
 * with Multimine and not with {@code -Dcamafy.multimineRules=false} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "atomicstryker.multimine.common.MultiMineServer", remap = false)
public abstract class MultiMineServerMatchMixin {

    @Inject(method = "onClientSentPartialBlockPacket", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$refused(ServerPlayer player, int x, int y, int z, float progress, CallbackInfo ci) {
        if (MatchSwitches.refused(player, MatchSwitches.SHARED_MINING)) ci.cancel();
    }
}
