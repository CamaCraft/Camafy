package net.camacraft.camafy.util.log;

import org.slf4j.Logger;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Logs a problem the first time it happens and stays quiet after, so a failure inside a
 * per-tick or per-frame path can't flood the log.
 */
public final class LogOnce {
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    private LogOnce() {}

    /** @return true the first time {@code key} is seen (and the message was logged). */
    public static boolean warn(Logger logger, String key, String message, Object... args) {
        if (!SEEN.add(key)) return false;
        logger.warn(message, args);
        return true;
    }

    public static boolean error(Logger logger, String key, String message, Object... args) {
        if (!SEEN.add(key)) return false;
        logger.error(message, args);
        return true;
    }

    /** Forget a key, e.g. after the thing it guarded was reset. */
    public static void reset(String key) {
        SEEN.remove(key);
    }
}
