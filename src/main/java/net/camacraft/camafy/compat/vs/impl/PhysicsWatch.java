package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes down in the log when Valkyrien Skies' physics falls behind, and what its thread was busy with. VS steps every ship
 * sixty times a second on a thread of its own, so when a step takes too long ships stutter (a rotor turning a few degrees once
 * or twice a second) while the server's tick rate stays at twenty and nothing says "Can't keep up".
 *
 * <p>A second in which fewer than {@value #SLOW} steps finished is a slow one; from the second such second in a row the physics
 * thread's stack is read every {@value #SAMPLE_MS} ms, and the {@value #REPORT_AFTER}th writes one line with the steps a second,
 * the longest step and where the samples were (the innermost frame, and the first frame of a mod's or VS's own code), then one
 * line at most every {@value #QUIET_S} seconds while it lasts and one when it is over. Costs two clock reads a step otherwise.
 * It changes nothing in the game. {@code -Dcamafy.physicsWatch=false} turns it off. Since 0.1.168.
 */
public final class PhysicsWatch {
    private static final boolean ON = !"false".equalsIgnoreCase(System.getProperty("camafy.physicsWatch"));
    /** Steps a second under which the physics is behind (of 60). */
    private static final int SLOW = 40;
    private static final int REPORT_AFTER = 3;
    private static final int SAMPLE_MS = 10;
    private static final int QUIET_S = 60;

    private static volatile Thread physics;
    /** When the step now running began (ns), or 0 between steps. */
    private static volatile long began;
    private static volatile long steps;
    private static volatile long longest;
    private static Thread watcher;
    /** The last whole second's steps and its longest step in ms (the pack harness). */
    public static volatile int lastSteps = -1;
    public static volatile double lastLongestMs;

    private PhysicsWatch() {
    }

    /** Physics thread: a step begins. */
    static void begin() {
        if (!ON) return;
        Thread now = Thread.currentThread();
        if (physics != now) {
            physics = now;
            start();
        }
        began = System.nanoTime();
    }

    /** Physics thread: the step is done. */
    static void end() {
        long b = began;
        if (!ON || b == 0L) return;
        long took = System.nanoTime() - b;
        if (took > longest) longest = took;
        steps++;
        began = 0L;
    }

    private static synchronized void start() {
        if (watcher != null && watcher.isAlive()) return;
        Thread t = new Thread(PhysicsWatch::watch, "Camafy ship physics watch");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        watcher = t;
        t.start();
    }

    private static void watch() {
        int slow = 0;
        boolean told = false;
        long quietUntil = 0L;
        Map<String, Integer> inner = new HashMap<>(), ours = new HashMap<>();
        int samples = 0;
        try {
            while (true) {
                Thread target = physics;
                if (target == null || !target.isAlive()) return; // the next physics thread starts another watch
                long from = steps, start = System.nanoTime();
                longest = 0L;
                if (slow == 0) {
                    Thread.sleep(1000L);
                } else {
                    while (System.nanoTime() - start < 1_000_000_000L) {
                        Thread.sleep(SAMPLE_MS);
                        if (began == 0L) continue;
                        StackTraceElement[] stack = target.getStackTrace();
                        if (stack.length == 0) continue;
                        samples++;
                        inner.merge(name(stack[0]), 1, Integer::sum);
                        ours.merge(caller(stack), 1, Integer::sum);
                    }
                }
                double seconds = (System.nanoTime() - start) * 1.0e-9;
                int rate = (int) Math.round((steps - from) / seconds);
                long b = began;
                double worst = Math.max(longest, b == 0L ? 0L : System.nanoTime() - b) * 1.0e-6;
                lastSteps = rate;
                lastLongestMs = worst;
                // no step at all and none running: the world is paused or the thread waits for the game, not behind
                if (rate >= SLOW || steps == from && b == 0L) {
                    if (told) Camafy.LOGGER.info("[Camafy] ship physics keeps up again ({} steps a second)", rate);
                    slow = 0;
                    told = false;
                    samples = 0;
                    inner.clear();
                    ours.clear();
                    continue;
                }
                slow++;
                if (slow >= REPORT_AFTER && System.nanoTime() - quietUntil >= 0L) {
                    Camafy.LOGGER.warn(String.format(Locale.ROOT, "[Camafy] ship physics is behind: %d steps a second of 60, the longest %.0f ms; "
                            + "ships will stutter. Its thread was in: %s | by code: %s", rate, worst, top(inner, samples), top(ours, samples)));
                    told = true;
                    quietUntil = System.nanoTime() + QUIET_S * 1_000_000_000L;
                    samples = 0;
                    inner.clear();
                    ours.clear();
                }
            }
        } catch (InterruptedException e) {
            // the game is closing
        } catch (Throwable e) {
            Camafy.LOGGER.warn("[Camafy] the ship physics watch stopped: {}", e.toString());
        }
    }

    private static String name(StackTraceElement e) {
        String c = e.getClassName();
        return c.substring(c.lastIndexOf('.') + 1) + '.' + e.getMethodName();
    }

    /** The first frame that is neither the JDK's nor a library's: whose code the time goes to. */
    private static String caller(StackTraceElement[] stack) {
        for (StackTraceElement e : stack) {
            String c = e.getClassName();
            if (c.startsWith("java.") || c.startsWith("jdk.") || c.startsWith("sun.") || c.startsWith("kotlin") || c.startsWith("org.joml.")
                    || c.startsWith("it.unimi.")) continue;
            return name(e) + ':' + e.getLineNumber();
        }
        return name(stack[0]);
    }

    private static String top(Map<String, Integer> counts, int samples) {
        if (samples == 0) return "nothing sampled";
        List<Map.Entry<String, Integer>> all = new ArrayList<>(counts.entrySet());
        all.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(5, all.size()); i++) {
            if (i > 0) out.append(", ");
            out.append(all.get(i).getKey()).append(' ').append(Math.round(all.get(i).getValue() * 100.0F / samples)).append('%');
        }
        return out.toString();
    }
}
