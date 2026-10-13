package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.valkyrienskies.mod.common.VSGameUtilsKt;
import org.valkyrienskies.mod.common.util.MinecraftPlayer;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/**
 * A player who dies (or comes back from the End) stays the same player to Valkyrien Skies
 * ({@code valkyrienSkies.respawnedPlayersKeepTheirShips}; {@code -Dcamafy.respawnKeepsShips=false} turns it off for a run).
 *
 * <p>The owner (2026-10-12): "Sometimes when I die, valkyrien skies ships turn invisible, and when I try to walk where
 * they should be, I get stuck rubber banding". Minecraft makes a new {@code ServerPlayer} for a respawn; Valkyrien Skies
 * 2.4.11 wraps each player object in a {@code MinecraftPlayer} that holds it by a weak reference, and its core keeps
 * whichever wrapper first went into its tables (wrappers are equal by UUID, so the new player's never replaces the old
 * one there): the chunk watchers of every ship the player was near, the ships it was sent. Those answer with the dead
 * player object until the garbage collector takes it, and then with nothing: VS's chunk map hook skips a collected
 * player, so the ship chunks and block changes of the ships round the player went to nobody, and a wrapper asked for its
 * player threw. Here the dead player's wrapper is pointed at the new player the moment it is made, so every table VS
 * keeps reaches the live player, in its own dimension.
 *
 * <p>Server thread ({@code PlayerEvent.Clone}).
 *
 * @since 0.1.38
 */
public final class RespawnedPlayers {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.respawnKeepsShips"));
    private static volatile Field reference;
    private static volatile boolean broken;
    private static volatile int rebound;

    private RespawnedPlayers() {}

    /** {@code PlayerEvent.Clone}: the old player's wrapper now holds the new player. */
    public static void onClone(PlayerEvent.Clone event) {
        if (broken || FORCED_OFF || !CamafyConfig.respawnedPlayersKeepTheirShips()) return;
        Player now = event.getEntity(), was = event.getOriginal();
        if (!(now instanceof ServerPlayer) || was == null || was == now) return;
        try {
            MinecraftPlayer old = VSGameUtilsKt.getPlayerWrapper(was);
            if (old == null || old == VSGameUtilsKt.getPlayerWrapper(now)) return;
            Field f = reference;
            if (f == null) {
                f = MinecraftPlayer.class.getDeclaredField("playerEntityReference");
                f.setAccessible(true);
                reference = f;
            }
            f.set(old, new WeakReference<Player>(now));
            rebound++;
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vs:respawned-players",
                    "Camafy can't point Valkyrien Skies at a respawned player (valkyrienSkies.respawnedPlayersKeepTheirShips): {}", t.toString());
        }
    }

    /** Wrappers pointed at a new player so far (for the harness). */
    public static int rebound() {
        return rebound;
    }
}
