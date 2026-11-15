package net.camacraft.camafy.mixin.multimineguard;

import net.camacraft.camafy.compat.multimine.MultiMineGuard;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Multimine's server takes a client's digging progress only for a loaded block within reach that can be dug, and no
 * faster than digging by hand, and players digging one block together add up ({@link MultiMineGuard}). Plain Mixin, by
 * name ({@code @Pseudo}), optional; applied only with Multimine and not with {@code -Dcamafy.multimineGuard=false}
 * ({@code CamafyMixinPlugin}). Both injectors ask the same question of the guard, so their order does not matter.
 */
@Pseudo
@Mixin(targets = "atomicstryker.multimine.common.MultiMineServer", remap = false)
public abstract class MultiMineServerGuardMixin {

    @Inject(method = "onClientSentPartialBlockPacket", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$guard(ServerPlayer player, int x, int y, int z, float progress, CallbackInfo ci) {
        if (MultiMineGuard.refuse(player, x, y, z, progress)) ci.cancel();
    }

    @ModifyVariable(method = "onClientSentPartialBlockPacket", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private float camafy$heldToDigging(float progress, ServerPlayer player, int x, int y, int z) {
        return MultiMineGuard.allowed(this, player, x, y, z, progress);
    }
}
