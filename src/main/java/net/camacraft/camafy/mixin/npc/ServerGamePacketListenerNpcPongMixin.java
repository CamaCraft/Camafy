package net.camacraft.camafy.mixin.npc;

import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.network.protocol.game.ServerboundPongPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A client's answer to the ping that follows a player NPC's pairing ({@link NpcLooks#answered}): vanilla's handler does
 * nothing with pongs. Runs on the network thread. Not cancelling, so other mods' handlers run as before. Since 0.1.66.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerNpcPongMixin {
    @Inject(method = "handlePong", at = @At("HEAD"), require = 0)
    private void camafy$npcEntryAnswered(ServerboundPongPacket packet, CallbackInfo ci) {
        NpcLooks.answered((ServerGamePacketListenerImpl) (Object) this, packet.getId());
    }
}
