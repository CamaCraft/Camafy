package net.camacraft.camafy.watchdog;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What the dedicated server's watchdog measures (patch {@code watchdog_stuck_tick_only}).
 *
 * <p>Vanilla's watchdog compares the clock with the server's <em>next tick time</em>, which is the schedule, not the
 * tick: it moves on by one tick length per tick run, and the loop only skips ahead ("Can't keep up!") once it is two
 * seconds behind and fifteen seconds of schedule (300 ticks) have passed since the last skip. A server whose ticks
 * take more than a quarter of a second each for those 300 ticks is therefore 60 s behind its schedule before it may
 * skip, and the watchdog reports "a single server tick took 60 seconds" and stops it, although every tick ended and
 * the server was answering (the live server on 2026-12-13: about 300 ticks of 270 ms).
 *
 * <p>With the patch the watchdog compares the clock with the later of the schedule and the moment the tick in hand
 * began. On a server that keeps up that is the schedule, as before, so a tick that never ends is stopped at the same
 * moment as without the patch; on a server that is behind it is the tick's own start, so a stuck tick is still
 * stopped {@code max-tick-time} after it began, and ticks that are slow but end are left to the loop's own catch-up.
 * Nothing in the tick loop changes: its schedule, its catch-up, its warnings and {@code /tick} stay as they are.
 *
 * @since 0.1.154
 */
public final class StuckTickWatch {
    public static final String PATCH = "watchdog_stuck_tick_only";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final boolean ON = Patches.isOn(PATCH);
    private static final long NOTE_EVERY_MILLIS = 60_000L;
    /** {@code max-tick-time}, known once the watchdog has looked for the first time; 0 until then and without one. */
    private static volatile long maxTickTime;
    /** Server thread only. */
    private static long lastNote = Long.MIN_VALUE / 2;

    private StuckTickWatch() {}

    /** The server's side: when the tick in hand began, by {@link Util#getMillis()}; 0 before the first tick. */
    public interface Holder {
        long camafy$tickStartedMillis();
    }

    /**
     * The time the watchdog holds the clock against, given the server's next tick time. Called on the watchdog's
     * thread.
     */
    public static long reference(Object server, long nextTickTime, long maxTickTime) {
        if (!ON || !(server instanceof Holder holder)) return nextTickTime;
        StuckTickWatch.maxTickTime = maxTickTime;
        return Math.max(nextTickTime, holder.camafy$tickStartedMillis());
    }

    /**
     * A tick begins, on the server thread: says once a minute at most that the schedule is further behind than
     * {@code max-tick-time}, the state in which the watchdog used to stop the server, so a log shows what happened.
     */
    public static void tickStarted(long now, long nextTickTime) {
        long max = maxTickTime;
        if (max <= 0L) return;
        long behind = now - nextTickTime;
        if (behind <= max || now - lastNote < NOTE_EVERY_MILLIS) return;
        lastNote = now;
        LOGGER.warn("[Camafy] The server is {} s behind its schedule after slow ticks. Each tick still ends, so the watchdog leaves it running: "
                        + "it stops the server when one tick runs for max-tick-time ({} s; patch {}).",
                String.format(java.util.Locale.ROOT, "%.1f", behind / 1000.0), max / 1000L, PATCH);
    }
}
