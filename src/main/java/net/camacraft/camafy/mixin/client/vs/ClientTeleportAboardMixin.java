package net.camacraft.camafy.mixin.client.vs;

import net.camacraft.camafy.client.vs.AboardPlaceClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A position sent to a player that got out of a vehicle on a moving ship is taken on that ship ({@link AboardPlaceClient}). */
@Mixin(ClientPacketListener.class)
public abstract class ClientTeleportAboardMixin {
    @ModifyVariable(method = "handleMovePlayer", at = @At("HEAD"), argsOnly = true)
    private ClientboundPlayerPositionPacket camafy$onTheShip(ClientboundPlayerPositionPacket packet) {
        return AboardPlaceClient.place(packet);
    }

    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void camafy$carried(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        AboardPlaceClient.done();
    }
}
