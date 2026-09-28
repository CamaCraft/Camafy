package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.Camafy;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

/**
 * Valkyrien Skies ships feel Ad Astra's gravity (0.1.8): none in its orbits, a sixth of Earth's on
 * the Moon, and so on for every planet in its data. VS gives every dimension without a
 * {@code vs_dimension_parameters} datapack entry Earth's gravity, and Ad Astra ships none. The
 * work is done in {@code impl.AdAstraShipGravity}, which has the details; here are only the
 * server events and the failure guard. Off with {@code valkyrienSkies.adAstraShipGravity} in
 * {@code camafy-common.toml}. {@link Ships#dimensionGravity}, {@link Ships#shipGravity} and
 * {@link ShipRef#gravity} read the gravity it sets.
 */
final class ShipGravitySync {
    private ShipGravitySync() {}

    /** After the datapacks load and before the levels are built, where VS reads its table. */
    static void onServerAboutToStart(ServerAboutToStartEvent event) {
        VsBackend b = VsSupport.ready(VsSupport.SHIP_GRAVITY_SYNC);
        if (b == null) return;
        try {
            String line = b.syncAdAstraGravity(event.getServer());
            if (line != null) Camafy.LOGGER.info(line);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.SHIP_GRAVITY_SYNC, t);
        }
    }

    /** A {@code /reload} (no player: every player's data is resent) has given VS a fresh table. */
    static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) return;
        VsBackend b = VsSupport.ready(VsSupport.SHIP_GRAVITY_SYNC);
        if (b == null) return;
        try {
            String line = b.resyncAdAstraGravity();
            if (line != null) Camafy.LOGGER.warn(line);
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.SHIP_GRAVITY_SYNC, t);
        }
    }

    static void onServerStopped(ServerStoppedEvent event) {
        VsBackend b = VsSupport.ready(VsSupport.SHIP_GRAVITY_SYNC);
        if (b == null) return;
        try {
            b.clearAdAstraGravity();
        } catch (Throwable t) {
            VsSupport.fail(VsSupport.SHIP_GRAVITY_SYNC, t);
        }
    }
}
