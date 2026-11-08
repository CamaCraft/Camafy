package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.level.ServerPlayer;
import net.spaceeye.vmod.physgun.PlayerPhysgunState;
import net.spaceeye.vmod.physgun.ServerPhysgunState;
import net.spaceeye.vmod.physgun.ServerPhysgunStateKt;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;

import java.util.Collection;
import java.util.concurrent.locks.ReentrantLock;

/**
 * VMod 1.9's physgun holds carried through a VS Genesis 0.7 travel ({@code genesis.travelCarriesPhysgunHolds}).
 *
 * <p><b>Why:</b> VMod's hold ({@code PlayerPhysgunState}) keeps, in world terms, where the held ship should be (the
 * player's eye plus their look times a distance) and how it should be turned ({@code idealRotation}, moved each tick by
 * the player's change of look). Genesis turns a travelling ship so the planet is under it and moves it into a world at
 * 1/16 (or 16 times back), but the hold kept the old world's orientation and distance: measured in harness
 * {@code spacespin_launch} (main pack, the owner's JVM, 2026-10-30), a raft lifted into space by the physgun with the
 * player on it was whirled round 0.6 s after arriving, 14.05 rad/s about one axis and nearly two turns in a second and a
 * half, until it faced the way it had faced in the overworld, and it was then held 16 times too far from the now
 * 1/16-size player (a standing player lost the deck).
 *
 * <p><b>How:</b> at the end of each Genesis travel ({@code GenesisTravelMotion.travelEnds}), every hold on one of the
 * travelling ships gets its ideal orientation turned by Genesis' rotation (as the ship was), its distance scaled by the
 * travel's scale, and the player's look taken afresh as the baseline (Genesis turned the player too, which VMod would
 * otherwise add to the ship once more on its next tick). Under the hold's {@code ReentrantLock} (VMod's physics thread
 * reads the hold under it), never its monitor (see {@code Impl.carry}).
 */
public final class VmodHolds {
    private static volatile boolean broken;
    private static volatile int carried;

    private VmodHolds() {}

    /** How many holds were carried since the start (for the harness). */
    public static int carriedCount() {
        return carried;
    }

    /** Whether a physgun holds the ship now (read without VMod's lock: for the log). Never throws. */
    public static boolean holding(long shipId) {
        if (broken || !ModPresence.isLoaded("the_vmod")) return false;
        try {
            return Impl.holding(shipId);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Server thread, at the end of a Genesis travel of {@code shipIds}. Never throws. */
    public static void carry(Collection<Long> shipIds, Quaterniondc rotation, double scale) {
        if (broken || shipIds.isEmpty() || !ModPresence.isLoaded("the_vmod")) return;
        try {
            Impl.carry(shipIds, rotation, scale);
        } catch (Throwable t) {
            broken = true;
            LogOnce.warn(Camafy.LOGGER, "camafy:vmod:holds",
                    "Camafy can't carry VMod's physgun holds through VS Genesis' travel (genesis.travelCarriesPhysgunHolds stands down): {}",
                    t.toString());
        }
    }

    /** VMod's types, loaded only when VMod is. */
    private static final class Impl {
        static void carry(Collection<Long> shipIds, Quaterniondc rotation, double scale) {
            for (PlayerPhysgunState state : ServerPhysgunState.INSTANCE.getPlayerStates().values()) {
                // the ReentrantLock only: VMod's physics-thread controller reads the hold under it (tryLock), and nothing
                // holds it while waiting for this thread. Never the same object's MONITOR here: VMod's packet handler
                // holds that on the network thread and can wait for the server thread while it does (the owner's server
                // froze for good that way, 2026-10-30; Physgun Unbound moves the handler to this thread)
                ReentrantLock lock = state.getLock();
                lock.lock();
                try {
                    if (!holds(state, shipIds)) continue;
                    state.setIdealRotation(new Quaterniond(rotation).mul(state.getIdealRotation()).normalize());
                    if (scale > 0.0 && Double.isFinite(scale)) state.setDistanceFromPlayer(state.getDistanceFromPlayer() * scale);
                    ServerPlayer player = state.getServerPlayer();
                    if (player != null) state.setPlayerLastRot(ServerPhysgunStateKt.playerRotToQuat(player.getXRot(), player.getYRot()));
                } catch (java.util.ConcurrentModificationException e) {
                    continue; // the caught ships changed under VMod's packet handler: that hold is the player's new one
                } finally {
                    lock.unlock();
                }
                carried++;
                Camafy.LOGGER.info("[Camafy] VMod's physgun hold on ship {} carried through VS Genesis' travel (distance x{})",
                        state.getMainShipId(), scale);
            }
        }

        static boolean holding(long shipId) {
            for (PlayerPhysgunState state : ServerPhysgunState.INSTANCE.getPlayerStates().values()) {
                if (state.getMainShipId() == shipId) return true;
            }
            return false;
        }

        private static boolean holds(PlayerPhysgunState state, Collection<Long> shipIds) {
            if (shipIds.contains(state.getMainShipId())) return true;
            for (Long id : state.getCaughtShipIds()) {
                if (shipIds.contains(id)) return true;
            }
            return false;
        }
    }
}
