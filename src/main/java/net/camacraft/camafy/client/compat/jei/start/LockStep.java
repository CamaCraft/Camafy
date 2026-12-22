package net.camacraft.camafy.client.compat.jei.start;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * A long piece of work on a thread of its own that only runs while another thread (the host) stands still for it, so
 * the two never touch the same data at the same time although neither knows about locks.
 *
 * <p>The host lends the worker a turn ({@link #open}) and takes it back ({@link #close}); the worker gives it back at the
 * next {@link #checkpoint} after its time is up. What the worker does that touches nothing of the host's can be marked
 * ({@link #enterFree}, {@link #exitFree}) and runs beside the host.</p>
 *
 * <p>Two ways to lock up are looked for. A worker that waits for something only the host can give it (a task handed to
 * the host's queue) doesn't hold the host: {@link #close} returns without the turn. A host that waits for a lock the
 * paused worker holds (a monitor, or a class the worker was initializing) lets the worker go on for a moment.</p>
 */
public final class LockStep {
    /** Ends the worker's stack at a checkpoint after {@link #abort}. An error of its own: work that survives a failing
     *  part catches exceptions and linkage errors, and must not survive this. */
    public static final class Stopped extends Error {
        private static final long serialVersionUID = 1L;

        Stopped() {
            super("stopped", null, false, false);
        }
    }

    private static final long MS = 1_000_000L;
    private static final long OPEN_ENDED = 3_600_000L * MS;
    private static final long LENT_AFTER = 250 * MS;
    private static final long LOCKED_AFTER = 1_000 * MS;
    private static final long STUCK_AFTER = 3_000 * MS;

    private final Object lock = new Object();
    private final Thread host = Thread.currentThread();
    private final Thread worker;
    private boolean turn;
    private boolean free;
    private volatile boolean done;
    private volatile boolean stop;
    private volatile boolean held;
    private volatile long sliceEnd = System.nanoTime();
    private volatile Throwable failure;

    private long openedAt;
    private long worked;
    private long longestHold;
    private int turns;
    private volatile int lent;
    private volatile int rescued;
    private long rescuedAt;

    public LockStep(String name, Runnable body) {
        worker = new Thread(() -> run(body), name);
        worker.setDaemon(true);
        worker.setContextClassLoader(host.getContextClassLoader());
        worker.start();
    }

    private void run(Runnable body) {
        try {
            synchronized (lock) {
                awaitTurn();
            }
            body.run();
        } catch (Stopped e) {
            // asked for
        } catch (Throwable t) {
            failure = t;
        } finally {
            synchronized (lock) {
                done = true;
                turn = false;
                free = false;
                lock.notifyAll();
            }
        }
    }

    public Thread worker() {
        return worker;
    }

    // ---- the worker's side ------------------------------------------------------------------------------------------

    /** The worker, where it can stand still: gives the turn back when its time is up. */
    public void checkpoint() {
        if (stop) throw new Stopped();
        if (held || System.nanoTime() - sliceEnd < 0) return;
        pause();
    }

    /** The worker gives its turn back now and waits for the next. */
    public void pause() {
        synchronized (lock) {
            turn = false;
            free = false;
            lock.notifyAll();
            awaitTurn();
        }
    }

    /** The worker waits for something the host brings about. */
    public void pauseUntil(BooleanSupplier until) {
        while (!until.getAsBoolean()) {
            if (stop) throw new Stopped();
            pause();
        }
    }

    /** From here to {@link #exitFree} the worker touches nothing of the host's: it needs no turn. */
    public void enterFree() {
        synchronized (lock) {
            turn = false;
            free = true;
            lock.notifyAll();
        }
    }

    public void exitFree() {
        synchronized (lock) {
            if (!free) return;
            free = false;
            awaitTurn();
        }
    }

    /** From here on the worker keeps its turn until it is done: the host waits for all of the rest. */
    public void hold() {
        held = true;
    }

    private void awaitTurn() {
        long from = System.nanoTime();
        StackTraceElement[] seen = null;
        long seenAt = from;
        // let on a moment ago: the host is most likely still after the same lock
        boolean again = rescued > 0 && from - rescuedAt < LOCKED_AFTER;
        while (!turn && !stop) {
            try {
                lock.wait(again ? 5 : 100);
            } catch (InterruptedException e) {
                stop = true;
            }
            if (turn || stop) break;
            long now = System.nanoTime();
            if (!again && now - from < LOCKED_AFTER) continue;
            ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(host.getId());
            boolean locked = info != null && info.getLockOwnerId() == worker.getId();
            if (!locked) {
                StackTraceElement[] stack = host.getStackTrace();
                if (seen == null || !Arrays.equals(seen, stack)) {
                    seen = stack;
                    seenAt = now;
                }
            }
            if (locked || now - seenAt > (again ? 20 * MS : STUCK_AFTER)) {
                rescued++;
                rescuedAt = now;
                sliceEnd = now + 20 * MS;
                return;
            }
        }
        if (stop) throw new Stopped();
    }

    // ---- the host's side --------------------------------------------------------------------------------------------

    /** Lends the worker a turn that lasts until {@link #close}. */
    public void open() {
        synchronized (lock) {
            if (done || free) return;
            openedAt = System.nanoTime();
            sliceEnd = openedAt + OPEN_ENDED;
            turn = true;
            turns++;
            lock.notifyAll();
        }
    }

    /**
     * Takes the turn back at {@code end} ({@link System#nanoTime}), waiting for the worker's next checkpoint. When it is
     * {@code late} by more than 40 ms and {@code late} isn't null, that hears it once, with the worker still at it.
     */
    public void close(long end, Runnable late) {
        synchronized (lock) {
            if (openedAt == 0) return;
            sliceEnd = end;
            int blocked = 0;
            while (turn && !done) {
                long left = end - System.nanoTime();
                try {
                    lock.wait(left > MS ? left / MS : 1);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
                long over = System.nanoTime() - end;
                if (over < 40 * MS || !turn || done) continue;
                if (late != null) {
                    late.run();
                    late = null;
                }
                if (over < LENT_AFTER) continue;
                // it waits for something else than its turn: only the host going on can end that
                Thread.State state = worker.getState();
                blocked = state == Thread.State.RUNNABLE ? 0 : blocked + 1;
                if (blocked > 20) {
                    lent++;
                    break;
                }
            }
            long now = System.nanoTime();
            worked += now - openedAt;
            longestHold = Math.max(longestHold, now - Math.max(end, openedAt));
            openedAt = 0;
        }
    }

    /** Ends the work at its next checkpoint and waits for that; false when it did not end in time. */
    public boolean abort(long timeoutMs) {
        stop = true;
        long end = System.nanoTime() + timeoutMs * MS;
        synchronized (lock) {
            lock.notifyAll();
            while (!done && System.nanoTime() - end < 0) {
                try {
                    lock.wait(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return done;
    }

    public boolean done() {
        return done;
    }

    public Throwable failure() {
        return failure;
    }

    /** How long the host stood still for the worker in all, in ns. */
    public long worked() {
        return worked;
    }

    /** The longest the host waited past the end of a turn, in ns. */
    public long longestHold() {
        return longestHold;
    }

    public String describe() {
        return turns + " turns" + (lent > 0 ? ", " + lent + " times waiting for the game" : "") + (rescued > 0 ? ", " + rescued + " times let on by itself" : "");
    }
}
