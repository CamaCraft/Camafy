package net.camacraft.camafy.mixin.network;

import net.camacraft.camafy.network.Disconnects;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The record of why a player left ({@link Disconnects}, 0.1.97): the server's own disconnect marks a kick (or the
 * keep-alive's time-out) while the connection is still open, and the end of the connection is recorded with its reason
 * before the player is taken off the server. Two plain injections at the head, nothing cancelled or changed.
 * {@code -Dcamafy.disconnectReasons=false} records nothing.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerDisconnectReasonMixin {

    @Inject(method = "disconnect(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void camafy$serverSent(Component reason, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        Disconnects.serverSent(self.player, self.connection, reason);
    }

    @Inject(method = "onDisconnect(Lnet/minecraft/network/chat/Component;)V", at = @At("HEAD"))
    private void camafy$ended(Component reason, CallbackInfo ci) {
        Disconnects.ended(((ServerGamePacketListenerImpl) (Object) this).player, reason);
    }
}
