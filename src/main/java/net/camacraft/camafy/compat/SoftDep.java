package net.camacraft.camafy.compat;

import net.camacraft.camafy.Camafy;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Supplier;

/**
 * Optional-mod integration, done the one safe way: the code that names the other mod's classes
 * lives in its own implementation class, which is only loaded when that mod is present, and any
 * failure (a renamed method after an update, say) switches the integration off instead of
 * crashing the game.
 * <pre>{@code
 * interface AquacultureHooks { float scale(ItemStack s); }
 * static final AquacultureHooks AQUA = SoftDep.load("aquaculture",
 *         "net.camacraft.nicecatch.compat.AquacultureHooksImpl", AquacultureHooks.class, s -> 1.0F);
 * }</pre>
 */
public final class SoftDep {
    private SoftDep() {}

    /**
     * Instantiates {@code implClassName} (public no-arg constructor) when {@code modId} is loaded,
     * else returns {@code fallback}. Any failure is logged once and gives {@code fallback}.
     */
    public static <T> T load(String modId, String implClassName, Class<T> type, T fallback) {
        if (!ModPresence.isLoaded(modId)) return fallback;
        try {
            Object impl = Class.forName(implClassName).getDeclaredConstructor().newInstance();
            return type.cast(impl);
        } catch (Throwable t) {
            Camafy.LOGGER.warn("Integration with '{}' ({}) failed to load and is disabled: {}", modId, implClassName, t.toString());
            return fallback;
        }
    }

    /**
     * A static method of another mod, looked up once. Returns null if the mod is missing or the
     * method doesn't exist, so callers can keep a working fallback.
     */
    public static MethodHandle findStatic(String modId, String owner, String name, MethodType type) {
        if (!ModPresence.isLoaded(modId)) return null;
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName(owner), name, type);
        } catch (Throwable t) {
            Camafy.LOGGER.warn("Integration with '{}': {}.{}{} is unavailable: {}", modId, owner, name, type, t.toString());
            return null;
        }
    }

    public static MethodHandle findVirtual(String modId, String owner, String name, MethodType type) {
        if (!ModPresence.isLoaded(modId)) return null;
        try {
            return MethodHandles.publicLookup().findVirtual(Class.forName(owner), name, type);
        } catch (Throwable t) {
            Camafy.LOGGER.warn("Integration with '{}': {}#{}{} is unavailable: {}", modId, owner, name, type, t.toString());
            return null;
        }
    }

    /**
     * Wraps calls into another mod: the first exception is logged and the guard trips, after
     * which every call returns its fallback. Keeps a broken integration from crashing each tick.
     */
    public static final class Guard {
        private final String name;
        private final Logger logger;
        private volatile boolean tripped;

        public Guard(String name) {
            this(name, Camafy.LOGGER);
        }

        public Guard(String name, Logger logger) {
            this.name = name;
            this.logger = logger;
        }

        public boolean tripped() {
            return tripped;
        }

        public <R> R call(Supplier<R> body, R fallback) {
            if (tripped) return fallback;
            try {
                return body.get();
            } catch (Throwable t) {
                trip(t);
                return fallback;
            }
        }

        public void run(Runnable body) {
            if (tripped) return;
            try {
                body.run();
            } catch (Throwable t) {
                trip(t);
            }
        }

        private void trip(Throwable t) {
            tripped = true;
            logger.error("{} failed and has been disabled for this session", name, t);
        }
    }
}
