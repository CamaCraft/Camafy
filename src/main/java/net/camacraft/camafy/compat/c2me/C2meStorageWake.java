package net.camacraft.camafy.compat.c2me;

import net.camacraft.camafy.CamafyConfig;

import java.util.concurrent.atomic.AtomicLong;

/**
 * C2ME 0.2.0-alpha.13's chunk storage threads can sleep on work ({@code c2me.storageThreadsAlwaysWake}).
 *
 * <p>C2ME replaces vanilla's chunk IO worker with one thread per region store ({@code C2MEStorageThread}). A request
 * is put on a queue, and the thread is woken only when the queue looked empty just before: a caller that looked while
 * another request was still queued, and added its own after the thread had emptied the queue and gone to sleep, wakes
 * nobody. From then on the queue is never empty, so no later read wakes the thread either: every chunk read of that
 * store waits until something is written to it. With the server thread itself waiting for such a read (a chunk loaded
 * synchronously), nothing is ever written: the game hangs. Otherwise it shows as chunks that take a minute or more to
 * load, with C2ME's own "Chunk read at pos ... took too long (> 1min)" in the log. Many readers at once make it
 * likelier: a new chunk in a new region makes vanilla scan that whole region for old chunks to blend with (1,024
 * reads), and every Valkyrien Skies ship lives in regions of its own.</p>
 *
 * <p>With the switch on the thread is woken after every request ({@code C2meStorageThreadWakeMixin}), and it sleeps
 * for a second at most. Nothing else about C2ME's storage changes. {@code -Dcamafy.c2meStorageWake=false} forces it
 * off for a run.</p>
 */
public final class C2meStorageWake {

    private static final AtomicLong WAKES = new AtomicLong();
    private static final String FORCED = System.getProperty("camafy.c2meStorageWake");

    private C2meStorageWake() {
    }

    /** Whether the storage threads are woken after every request (the config switch, or the system property). */
    public static boolean on() {
        if (FORCED != null && !FORCED.isBlank()) return Boolean.parseBoolean(FORCED.trim());
        return CamafyConfig.c2meStorageThreadsAlwaysWake();
    }

    /** Counts a wake-up given after a request (for the pack harness). */
    public static void woke() {
        WAKES.incrementAndGet();
    }

    /** How many wake-ups were given after requests (for the pack harness). */
    public static long wakes() {
        return WAKES.get();
    }
}
