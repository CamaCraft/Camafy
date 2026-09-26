package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.SoftDep;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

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
     * Handles a throwable caught around a backend call. A failure of the caller's own callback
     * is rethrown as it was; anything else came from VS and trips {@code guard} (logged once).
     */
    static void fail(SoftDep.Guard guard, Throwable t) {
        if (t instanceof CallbackFailure callback) throw VsSupport.<RuntimeException>sneaky(callback.getCause());
        guard.run(() -> {
            throw VsSupport.<RuntimeException>sneaky(t);
        });
    }

    /**
     * Wraps a caller's consumer so its exceptions can be told apart from VS's: they travel as
     * {@link CallbackFailure} and {@link #fail} unwraps them.
     */
    static <T> Consumer<T> callback(Consumer<T> consumer) {
        return value -> {
            try {
                consumer.accept(value);
            } catch (Throwable t) {
                throw new CallbackFailure(t);
            }
        };
    }

    @SuppressWarnings("unchecked")
    static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }

    /** Carries an exception thrown by caller code through a backend call. */
    static final class CallbackFailure extends RuntimeException {
        CallbackFailure(Throwable cause) {
            super(cause.toString(), cause, false, false);
        }
    }

    private static final class Holder {
        static final VsBackend BACKEND = SoftDep.load(MOD_ID, BACKEND_CLASS, VsBackend.class, null);
    }
}
