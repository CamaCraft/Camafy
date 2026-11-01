package net.camacraft.camafy.mixin.npc;

import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/** A player NPC is shown to clients as a player ({@link NpcLooks}). */
@Mixin(ServerEntity.class)
public abstract class ServerEntityNpcMixin {
    @Shadow
    @Final
    private Entity entity;
    @Shadow
    @Final
    private Consumer<Packet<?>> broadcast;

    @ModifyVariable(method = "sendPairingData", at = @At("HEAD"), argsOnly = true)
    private Consumer<Packet<ClientGamePacketListener>> camafy$npcPairing(Consumer<Packet<ClientGamePacketListener>> consumer) {
        return NpcLooks.wrapPairing(entity, consumer);
    }

    @Inject(method = "broadcastAndSend", at = @At("HEAD"), cancellable = true)
    private void camafy$npcData(Packet<?> packet, CallbackInfo ci) {
        if (NpcLooks.broadcast(entity, packet, broadcast)) ci.cancel();
    }

    /** After the pairing bundle: the list entry is taken out of the client's list once it has the player (0.1.66). */
    @Inject(method = "addPairing", at = @At("TAIL"))
    private void camafy$npcPaired(ServerPlayer player, CallbackInfo ci) {
        NpcLooks.paired(entity, player);
    }

    @Inject(method = "removePairing", at = @At("TAIL"))
    private void camafy$npcUnpaired(ServerPlayer player, CallbackInfo ci) {
        NpcLooks.unpaired(entity, player);
    }
}
