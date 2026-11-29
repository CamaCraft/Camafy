package net.camacraft.camafy.client.itemstats;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.itemstats.ItemStatRules;
import net.camacraft.camafy.itemstats.ItemStats;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;

/**
 * The client's copy of the server's item stat rules (0.1.134, patch {@code item_stats}): taken from
 * {@code camafy:itemstats} and handed back when the session ends. In single player the client shares the integrated
 * server's own rules and nothing is copied.
 */
public final class ItemStatsClient {
    private static int received;

    private ItemStatsClient() {}

    public static void init(IEventBus forge) {
        if (!ItemStats.enabled()) return;
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            // posted from every Minecraft.clearLevel, also the one that starts a single-player world: only a session
            // that had a player and wasn't single player hands its copy back
            if (e.getPlayer() != null && !Minecraft.getInstance().hasSingleplayerServer()) ItemStats.setClientRules(ItemStatRules.EMPTY);
        });
    }

    /** Rules from the server (JSON text), on the client thread. */
    public static void onRules(String json) {
        received++;
        if (Minecraft.getInstance().hasSingleplayerServer()) return;
        try {
            ItemStats.setClientRules(ItemStatRules.fromJsonText(json, new ArrayList<>()));
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] item stats: the server's rules couldn't be read: {}", e.toString());
        }
    }

    /** How many times the server sent its rules this run (tests). */
    public static int received() {
        return received;
    }
}
