package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.render.ShipShadows;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the ship shadows that a block changed on the client, so a Valkyrien Skies ship whose blocks
 * changed rebuilds its shadow shape (which is cached, never rebuilt per frame). Every block change
 * the client applies, from a single block or a section update, passes through this method.
 *
 * @since 0.1.19
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelShipShadowMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void camafy$shipBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (oldState != newState) ShipShadows.blockChanged((ClientLevel) (Object) this, pos);
    }
}
