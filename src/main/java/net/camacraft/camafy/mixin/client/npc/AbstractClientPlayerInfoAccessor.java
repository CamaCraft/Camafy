package net.camacraft.camafy.mixin.client.npc;

import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A client player's own copy of its list entry, looked up (and kept) on the first call ({@code client.npc.NpcListEntries}). */
@Mixin(AbstractClientPlayer.class)
public interface AbstractClientPlayerInfoAccessor {
    @Invoker("getPlayerInfo")
    PlayerInfo camafy$playerInfo();
}
