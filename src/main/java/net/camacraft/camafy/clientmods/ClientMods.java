package net.camacraft.camafy.clientmods;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.ConnectionData;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Mods a server demands of every joining client, and True Darkness held the same on all of them ({@code [clientMods]}
 * and {@code [darkness]} in camafy-common.toml; 0.1.74). Forge's login handshake gives the server the list of mods each
 * client runs ({@link ConnectionData#getModList()}), so a client-only mod the server can't run itself (True Darkness
 * crashes a dedicated server at construction) can still be required: a player whose client lacks one is disconnected
 * right after login with {@code clientMods.refusedMessage}. A client that has True Darkness is then sent the server's
 * settings for it on {@code camafy:darkness} ({@link DarknessSync}), which its Camafy keeps in force while connected.
 * A modified client can lie in the handshake, so this stops the mod being left out, not a determined cheat; and a
 * shader pack replaces the lightmap True Darkness darkens, so it is complete only where shaders are controlled too.
 */
public final class ClientMods {
    private ClientMods() {
    }

    public static void init(IEventBus forge) {
        DarknessSync.init();
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || !ClientModsConfig.enabled()) return;
            List<String> mods = clientMods(p);
            if (mods == null) return; // no Forge handshake on this connection: nothing to check
            List<String> missing = missing(mods, required());
            if (!missing.isEmpty()) {
                Camafy.LOGGER.info("[Camafy] {} refused: their client lacks {}", p.getGameProfile().getName(), missing);
                p.connection.disconnect(refusal(missing));
                return;
            }
            if (ClientModsConfig.darknessEnforceSettings() && mods.contains(DarknessSync.MOD_ID)) DarknessSync.send(p);
        });
    }

    /**
     * The mod ids a player's client reported in Forge's login handshake, or null when the connection carries no
     * handshake data (a connection Forge never negotiated).
     */
    public static List<String> clientMods(ServerPlayer player) {
        if (player.connection == null) return null;
        Connection connection = player.connection.connection;
        if (connection == null) return null;
        ConnectionData data = NetworkHooks.getConnectionData(connection);
        return data == null ? null : data.getModList();
    }

    /** The mod ids every client must have: {@code clientMods.required} plus True Darkness when {@code darkness.required}. */
    public static List<String> required() {
        List<String> out = new ArrayList<>();
        for (String id : ClientModsConfig.required()) {
            String trimmed = id.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty() && !out.contains(trimmed)) out.add(trimmed);
        }
        if (ClientModsConfig.darknessRequired() && !out.contains(DarknessSync.MOD_ID)) out.add(DarknessSync.MOD_ID);
        return out;
    }

    /** The required mod ids a client's list lacks, in the required order. */
    public static List<String> missing(Collection<String> clientMods, Collection<String> required) {
        List<String> out = new ArrayList<>();
        for (String id : required) {
            if (!clientMods.contains(id) && !out.contains(id)) out.add(id);
        }
        return out;
    }

    /** The message a refused player sees. */
    public static Component refusal(List<String> missing) {
        return Component.literal(ClientModsConfig.refusedMessage().replace("{mods}", String.join(", ", missing)));
    }
}
