package net.camacraft.camafy.client.social;

import net.camacraft.camafy.social.DisplayNames;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.UUID;

/**
 * The client's side of {@link DisplayNames} (0.1.134): a shown name the server sent is put on the player's entity at
 * once (the game keeps a player's display name once worked out), so the name tag above their head follows; the names
 * go when the connection ends. Nothing until a server sends one.
 */
public final class DisplayNamesClient {
    private DisplayNamesClient() {}

    public static void init(IEventBus forgeBus) {
        forgeBus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> DisplayNames.clearClient());
    }

    /** The server changed {@code id}'s shown name: their entity, when it is in view, works its name out again. */
    public static void refresh(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Player p = mc.level.getPlayerByUUID(id);
        if (p != null) p.refreshDisplayName();
    }
}
