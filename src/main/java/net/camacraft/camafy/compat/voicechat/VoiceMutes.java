package net.camacraft.camafy.compat.voicechat;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players a server mod holds silent in Simple Voice Chat for a while: their microphone packets are dropped before
 * anyone hears them, proximity and team voice alike (a minigame's silent stage, a meeting where only one may
 * speak). Each mod mutes under its own id and takes its own mutes back; a player is silent while any mod holds
 * them. Plain data, read on Simple Voice Chat's thread: nothing here touches the game.
 *
 * <p>Without Simple Voice Chat nothing asks this, and muting does nothing.
 * @since 0.1.92
 */
public final class VoiceMutes {
    private static final Map<UUID, Set<ResourceLocation>> MUTED = new ConcurrentHashMap<>();

    private VoiceMutes() {}

    /** Holds the player silent for {@code owner} until {@link #unmute} or {@link #clear}. */
    public static void mute(ResourceLocation owner, UUID player) {
        MUTED.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet()).add(owner);
    }

    public static void unmute(ResourceLocation owner, UUID player) {
        Set<ResourceLocation> owners = MUTED.get(player);
        if (owners == null) return;
        owners.remove(owner);
        if (owners.isEmpty()) MUTED.remove(player, owners);
    }

    /** Takes back every mute of {@code owner}. */
    public static void clear(ResourceLocation owner) {
        for (UUID player : MUTED.keySet()) unmute(owner, player);
    }

    /** Whether any mod holds the player silent. */
    public static boolean muted(UUID player) {
        Set<ResourceLocation> owners = MUTED.get(player);
        return owners != null && !owners.isEmpty();
    }
}
