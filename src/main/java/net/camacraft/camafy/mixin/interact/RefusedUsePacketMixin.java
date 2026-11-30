package net.camacraft.camafy.mixin.interact;

import net.camacraft.camafy.interact.RefusedUses;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code refused_use_resync} (0.1.138): marks the start and the end of the server's handling of a player's
 * use-on-block and use packets, so {@link RefusedUses} can send the hand's slot back after a refused use. Plain
 * {@code @Inject}s at the head and every return (they stack with other mods' injections into these methods); the head
 * also runs on the network thread's first pass, which {@link RefusedUses#begin} ignores.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class RefusedUsePacketMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleUseItemOn", at = @At("HEAD"))
    private void camafy$beginUseOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        RefusedUses.begin(player);
    }

    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void camafy$endUseOn(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        RefusedUses.endUseOn(player, packet.getHand());
    }

    @Inject(method = "handleUseItem", at = @At("HEAD"))
    private void camafy$beginUse(ServerboundUseItemPacket packet, CallbackInfo ci) {
        RefusedUses.begin(player);
    }

    @Inject(method = "handleUseItem", at = @At("RETURN"))
    private void camafy$endUse(ServerboundUseItemPacket packet, CallbackInfo ci) {
        RefusedUses.endUse(player, packet.getHand());
    }
}
