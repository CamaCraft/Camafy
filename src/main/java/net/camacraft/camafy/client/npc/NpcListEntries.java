package net.camacraft.camafy.client.npc;

import net.camacraft.camafy.mixin.client.npc.AbstractClientPlayerInfoAccessor;
import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.protocol.game.ClientboundAddPlayerPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * The client's half of {@code npc.NpcLooks}' player-list removal (0.1.66): right after a player is made from its list entry
 * ({@code ClientPacketListener.handleAddPlayer}, mixin {@code client.npc.ClientPacketListenerNpcEntryMixin}) the player
 * looks its entry up for good, as vanilla does on the player's first tick, and an entry the server marked as an NPC's
 * ({@link NpcLooks#MARKER}, sent only while the server's {@code npcLooks.hiddenFromPlayerList} is on) is taken out of the
 * list at once: no tick goes by with the NPC among the online players (chat completion, Forge's tab list). The server
 * takes it out a second after the client's answer to its ping anyway; this only closes that second, and the server's
 * removal then finds nothing to remove. {@code -Dcamafy.npcsHiddenFromPlayerList=false} turns it off here too.
 */
public final class NpcListEntries {
    /** For tests (set by reflection): false does nothing here, as on a client without Camafy. */
    public static volatile boolean enabled = true;
    /** How many marked entries this client took out itself (for tests). */
    public static volatile int takenOut;

    private NpcListEntries() {}

    /** After {@code handleAddPlayer} (on the client thread). */
    public static void added(ClientPacketListener listener, ClientboundAddPlayerPacket packet) {
        if (!enabled || "false".equals(System.getProperty("camafy.npcsHiddenFromPlayerList")) || Minecraft.getInstance().level == null) return;
        Entity entity = Minecraft.getInstance().level.getEntity(packet.getEntityId());
        if (!(entity instanceof AbstractClientPlayer player) || !player.getUUID().equals(packet.getPlayerId())) return;
        // what the first tick would do: the player keeps this entry (skin, model, game mode) whatever becomes of the list
        PlayerInfo info = ((AbstractClientPlayerInfoAccessor) player).camafy$playerInfo();
        if (info == null || !info.getProfile().getProperties().containsKey(NpcLooks.MARKER)) return;
        listener.handlePlayerInfoRemove(new ClientboundPlayerInfoRemovePacket(List.of(packet.getPlayerId())));
        takenOut++;
    }
}
