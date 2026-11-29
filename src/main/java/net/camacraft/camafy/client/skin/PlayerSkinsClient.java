package net.camacraft.camafy.client.skin;

import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.camacraft.camafy.mixin.client.npc.AbstractClientPlayerInfoAccessor;
import net.camacraft.camafy.mixin.client.skin.PlayerInfoTexturesAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The client's side of {@code skin.PlayerSkins} (0.1.134): a skin the server gives a listed player is put on that
 * entry at once. The entry's profile takes the skin's signed {@code textures} property and the entry is told its
 * textures were never asked for, so the game's own lookup runs again the next time the player is drawn and finds the
 * property (no request to Mojang; the game checks the signature as for any skin). The skin drawn before stays until
 * the new one is ready, so nobody flashes the default skin. Because the local player is drawn from their own list
 * entry, they see the change on themselves. Every half second each given skin is held against its entry, so one that
 * the server listed again (or one that arrived before its entry) still gets it.
 *
 * <p>Only the skin is taken: the other account's cape and elytra (a Mojang or event cape comes in the same signed
 * value) are never shown. The entry keeps the cape and elytra it had when the skin was given (the player's own),
 * held every tick, since the game's lookup would put the other account's in. Nothing until a server sends a skin.</p>
 */
public final class PlayerSkinsClient {
    /** A given skin, with the entry's own cape and elytra textures (null: none) to keep under it. */
    private record Given(String value, String signature, ResourceLocation cape, ResourceLocation elytra) {}

    private static final String TEXTURES = "textures";
    private static final Map<UUID, Given> GIVEN = new HashMap<>();
    private static int tick;
    /** Entries a skin was put on this session (for tests). */
    public static volatile int applied;

    private PlayerSkinsClient() {}

    public static void init(IEventBus forgeBus) {
        forgeBus.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase != TickEvent.Phase.END || GIVEN.isEmpty()) return;
            if (++tick % 10 == 0) hold();
            keepOwnCapes();
        });
        forgeBus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> GIVEN.clear());
    }

    /** The server's word for {@code id}: this skin from now on, or (with {@code own}) their own again. */
    public static void onShow(UUID id, String value, String signature, boolean own) {
        PlayerInfo info = entry(id);
        if (own) {
            GIVEN.remove(id);
        } else if (!value.isEmpty()) {
            Given before = GIVEN.get(id);
            ResourceLocation cape = before != null ? before.cape : info == null ? null : textures(info).get(MinecraftProfileTexture.Type.CAPE);
            ResourceLocation elytra = before != null ? before.elytra : info == null ? null : textures(info).get(MinecraftProfileTexture.Type.ELYTRA);
            GIVEN.put(id, new Given(value, signature, cape, elytra));
        }
        if (info != null) put(info, value, signature);
    }

    private static Map<MinecraftProfileTexture.Type, ResourceLocation> textures(PlayerInfo info) {
        return ((PlayerInfoTexturesAccessor) info).camafy$textureLocations();
    }

    /** Under a given skin the entry shows its own cape and elytra (or none), never the other account's. */
    private static void keepOwnCapes() {
        if (Minecraft.getInstance().getConnection() == null) return;
        for (Map.Entry<UUID, Given> e : GIVEN.entrySet()) {
            PlayerInfo info = entry(e.getKey());
            if (info == null) continue;
            Map<MinecraftProfileTexture.Type, ResourceLocation> textures = textures(info);
            keep(textures, MinecraftProfileTexture.Type.CAPE, e.getValue().cape);
            keep(textures, MinecraftProfileTexture.Type.ELYTRA, e.getValue().elytra);
        }
    }

    private static void keep(Map<MinecraftProfileTexture.Type, ResourceLocation> textures, MinecraftProfileTexture.Type type, ResourceLocation own) {
        ResourceLocation now = textures.get(type);
        if (own == null) {
            if (now != null) textures.remove(type);
        } else if (!own.equals(now)) {
            textures.put(type, own);
        }
    }

    /**
     * The list entry {@code id} is drawn from: the connection's, or for a body whose entry was taken out of the list
     * again (an NPC shown as a player keeps the entry it was made from) the copy its player in the world holds.
     */
    private static PlayerInfo entry(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
        if (info != null || mc.level == null) return info;
        return mc.level.getPlayerByUUID(id) instanceof AbstractClientPlayer body ? ((AbstractClientPlayerInfoAccessor) body).camafy$playerInfo() : null;
    }

    /** The skin the server gave {@code id}'s entry (its textures value), or null. */
    public static String given(UUID id) {
        Given g = GIVEN.get(id);
        return g == null ? null : g.value;
    }

    private static void hold() {
        if (Minecraft.getInstance().getConnection() == null) return;
        for (Map.Entry<UUID, Given> e : GIVEN.entrySet()) {
            PlayerInfo info = entry(e.getKey());
            if (info == null) continue;
            if (!e.getValue().value.equals(current(info))) put(info, e.getValue().value, e.getValue().signature);
        }
    }

    private static String current(PlayerInfo info) {
        for (Property p : info.getProfile().getProperties().get(TEXTURES)) return p.getValue();
        return "";
    }

    private static void put(PlayerInfo info, String value, String signature) {
        PlayerInfoTexturesAccessor access = (PlayerInfoTexturesAccessor) info;
        synchronized (info) {
            PropertyMap props = info.getProfile().getProperties();
            props.removeAll(TEXTURES);
            Map<MinecraftProfileTexture.Type, ResourceLocation> textures = access.camafy$textureLocations();
            if (value.isEmpty()) {
                textures.clear(); // their own skin, unknown here: the game asks Mojang as for a new entry
            } else {
                props.put(TEXTURES, new Property(TEXTURES, value, signature.isEmpty() ? null : signature));
                // the cape and elytra: their own under a given skin (keepOwnCapes), read again from their own textures otherwise
                if (!GIVEN.containsKey(info.getProfile().getId())) {
                    textures.remove(MinecraftProfileTexture.Type.CAPE);
                    textures.remove(MinecraftProfileTexture.Type.ELYTRA);
                }
            }
            access.camafy$setPendingTextures(false);
        }
        applied++;
    }
}
