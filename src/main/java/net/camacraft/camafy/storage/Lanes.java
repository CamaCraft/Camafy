package net.camacraft.camafy.storage;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A store's threads. Calls for one record always go to the same thread, so what is asked for one after another is done
 * one after another. A call for another record waits only when it shares that thread.
 */
final class Lanes {
    private final ExecutorService[] lanes;

    /** {@code numbers} counts the threads in their names. */
    Lanes(int count, String name, AtomicInteger numbers) {
        lanes = new ExecutorService[Math.max(1, count)];
        for (int i = 0; i < lanes.length; i++) {
            lanes[i] = Executors.newFixedThreadPool(1, r -> {
                Thread t = new Thread(r, name + " #" + numbers.incrementAndGet());
                t.setDaemon(true);
                return t;
            });
        }
    }

    /** The thread of this record; with an empty key, one for what concerns the whole namespace. */
    Executor of(String ns, String key) {
        int hash = 31 * ns.hashCode() + key.hashCode();
        return lanes[Math.floorMod(hash ^ (hash >>> 16), lanes.length)];
    }

    /** Takes no new work and waits up to {@code seconds} for what was asked for already. */
    void close(int seconds) {
        for (ExecutorService lane : lanes) lane.shutdown();
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        try {
            for (ExecutorService lane : lanes) lane.awaitTermination(until - System.nanoTime(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
