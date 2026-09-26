package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import org.jetbrains.annotations.Nullable;
import org.valkyrienskies.core.api.events.ShipLoadEvent;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.api.VsApi;

import java.util.function.Consumer;

/**
 * Registers {@link CamafyForceQueue} with VS and attaches one to every server ship as it
 * loads, the pattern VS's own buoyancy attachment uses: the physics ship's listener list is
 * built from its attachments, so a ship has the hook from its very first physics step.
 */
final class ForceAttachments {
    private static volatile boolean registered;

    private ForceAttachments() {}

    /** Registers once; later calls just report the outcome. Throws if VS refuses. */
    static synchronized boolean setup() {
        if (registered) return true;
        VsApi api = ValkyrienSkies.api();
        api.registerAttachment(api.newAttachmentRegistrationBuilder(CamafyForceQueue.class)
                .useTransientSerializer()
                .key(CamafyForceQueue.KEY)
                .build());
        registered = true;
        api.getShipLoadEvent().on((Consumer<ShipLoadEvent>) event -> attach(event.getShip()));
        return true;
    }

    static boolean ready() {
        return registered && !CamafyForceQueue.broken();
    }

    /** The ship's queue, attaching one if it somehow lacks it; null when forces are off. */
    @Nullable
    static CamafyForceQueue of(LoadedServerShip ship) {
        if (!ready()) return null;
        CamafyForceQueue queue = ship.getAttachment(CamafyForceQueue.class);
        return queue != null ? queue : ship.getOrPutAttachment(CamafyForceQueue.class, CamafyForceQueue::new);
    }

    /** The queue if the ship already has one (never attaches). */
    @Nullable
    static CamafyForceQueue existing(LoadedServerShip ship) {
        return registered ? ship.getAttachment(CamafyForceQueue.class) : null;
    }

    /** Ship-load listener: must never throw back into VS. */
    private static void attach(LoadedServerShip ship) {
        try {
            ship.getOrPutAttachment(CamafyForceQueue.class, CamafyForceQueue::new);
        } catch (Throwable t) {
            LogOnce.error(Camafy.LOGGER, "camafy:vs:attach",
                    "Camafy could not attach its force hook to a loaded ship; forces on it will be missing: {}", t.toString());
        }
    }
}
