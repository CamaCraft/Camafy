package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.SoftDep;
import org.jetbrains.annotations.Nullable;

/**
 * The facade's shared plumbing: the lazily loaded backend and one failure guard per area, so a
 * VS change that breaks, say, entity dragging doesn't also switch off ship queries.
 */
final class VsSupport {
    static final String MOD_ID = "valkyrienskies";
    private static final String BACKEND_CLASS = "net.camacraft.camafy.compat.vs.impl.VsBackendImpl";

    /** Ship lookups, transforms, bounds and motion. */
    static final SoftDep.Guard CORE = new SoftDep.Guard("Camafy's Valkyrien Skies ship queries");
    /** VS's entity dragging state. */
    static final SoftDep.Guard ENTITIES = new SoftDep.Guard("Camafy's Valkyrien Skies entity dragging support");
    /** The shared force hook. */
    static final SoftDep.Guard FORCES = new SoftDep.Guard("Camafy's Valkyrien Skies ship forces");
    /** Raycasts, block mass and dimension gravity. */
    static final SoftDep.Guard EXTRAS = new SoftDep.Guard("Camafy's Valkyrien Skies raycast/mass/gravity support");
    /** VS's collision events (a beta VS API, so kept apart from everything else). */
    static final SoftDep.Guard COLLISIONS = new SoftDep.Guard("Camafy's Valkyrien Skies ship collision events");
    /** Camafy's own collision detection for VS backends without collision events. */
    static final SoftDep.Guard COLLISION_FALLBACK = new SoftDep.Guard("Camafy's Valkyrien Skies ship collision fallback");
    /** Ad Astra's gravity for VS ships (VS's parameter table). */
    static final SoftDep.Guard SHIP_GRAVITY_SYNC = new SoftDep.Guard("Camafy's Ad Astra gravity for Valkyrien Skies ships");
    /** Joints between ships (VS's joint classes live in its core's internal package). */
    static final SoftDep.Guard JOINTS = new SoftDep.Guard("Camafy's Valkyrien Skies ship joints");
    /** The scaled-ship physics fixes and the contact governor's server side. */
    static final SoftDep.Guard SHIP_SAFETY = new SoftDep.Guard("Camafy's Valkyrien Skies ship safety (scaled ships, contact governor)");
    /** Which ships VS's joints hold together (Clockwork bearings, VMod, Camafy's own joints). */
    static final SoftDep.Guard CONNECTIONS = new SoftDep.Guard("Camafy's Valkyrien Skies joint connections");

    private VsSupport() {}

    /** The backend if VS is present, the backend loaded and {@code guard} hasn't tripped. */
    @Nullable
    static VsBackend ready(SoftDep.Guard guard) {
        VsBackend backend = Holder.BACKEND;
        return backend == null || guard.tripped() ? null : backend;
    }

    /** Whether the backend loaded at all (VS present and linkable). */
    static boolean loaded() {
        return Holder.BACKEND != null;
    }

    /**
     * Handles a throwable caught around a backend call: it came from VS (or Camafy's use of
     * it), so {@code guard} trips and logs it once. Guarded regions therefore never run caller
     * code: arguments are validated before them and callbacks run after them, so a caller's
     * bug surfaces as an ordinary exception and can't switch VS support off for every mod.
     */
    static void fail(SoftDep.Guard guard, Throwable t) {
        guard.run(() -> {
            throw VsSupport.<RuntimeException>sneaky(t);
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }

    private static final class Holder {
        static final VsBackend BACKEND = SoftDep.load(MOD_ID, BACKEND_CLASS, VsBackend.class, null);
    }
}
