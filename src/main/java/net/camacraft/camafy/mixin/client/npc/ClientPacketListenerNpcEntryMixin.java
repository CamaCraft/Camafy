package net.camacraft.camafy.mixin.client.npc;

import net.camacraft.camafy.client.npc.NpcListEntries;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * After a player is made from its list entry: the player keeps the entry, and an NPC's entry leaves the list at once
 * ({@link NpcListEntries}). A TAIL injection (stacks with other mods'); on the network thread vanilla's handler throws
 * before reaching it and runs again on the client thread. Not required. Since 0.1.66.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerNpcEntryMixin {
    @Inject(method = "handleAddPlayer", at = @At("TAIL"), require = 0)
    private void camafy$npcEntry(ClientboundAddPlayerPacket packet, CallbackInfo ci) {
        NpcListEntries.added((ClientPacketListener) (Object) this, packet);
    }
}
