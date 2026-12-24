package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Valkyrien Skies 2.4.11's physics under {@code /tick} (tick.TickRates). VS simulates on its own thread at 60
 * ticks a second of real time, whatever the game does: frozen, the ships would sail on; at 5 a second they would
 * move four times too far a game tick; a sprint would leave them behind. VS has a synchronized mode of its own
 * ({@code synchronizePhysics}, re-read every game tick: the physics thread runs {@code physicsTicksPerGameTick}
 * ticks during each game tick and the game waits for them at the end), so whenever the command holds the clockwork
 * (frozen, stepping, sprinting, or any rate but 20) the two mixins on VS's pipeline and physics loop read that
 * mode as on with three physics ticks a game tick (60 a second's worth), and while the game's elements stand still
 * the physics tick itself is skipped (the loop's handshake still runs, nothing is simulated). A step of N ticks is
 * then exactly 3N physics ticks; a sprint and any rate keep ships in step with the game. At 20 a second, running,
 * VS is untouched.
 *
 * <p>Handing the thread back: VS's physics thread, having run its ticks, waits for the next game tick's signal, which
 * the game only sends in synchronized mode; VS itself would leave it waiting for good when the mode is switched
 * off live. So the loop iteration after the mode is read off wakes it once ({@link PhysicsLoopAccess#camafy$wake}:
 * the physics thread runs three ticks and finds the mode off), and a server stopping while the command holds the
 * clockwork is handed an unsynchronized pipeline first. A user whose config has synchronized physics on keeps it;
 * only the frozen skip applies to them.
 *
 * <p>No VS type is named here: the mixins (mixin.vs.VsPipelineTickRateMixin, VsPhysicsLoopTickRateMixin, gated to
 * VS 2.4.11 by CamafyMixinPlugin) implement the two interfaces and register themselves. Without them (another VS
 * build), ships ignore the command and one warning says so.
 */
public final class VsTickRate {
    /** The pipeline (VS's {@code VSPipelineImpl}): one physics tick, and the synchronized flag put down for a stop. */
    public interface PipelineAccess {
        void camafy$tickPhysics(double timeStep);

        void camafy$leaveSynchronized();
    }

    /** The physics loop (VS's background task): one wake-up of a thread waiting for the game's signal. */
    public interface PhysicsLoopAccess {
        void camafy$wake();
    }

    /** VS's physics thread runs 60 ticks a second of real time: three a game tick. */
    private static final int PHYSICS_TICKS_PER_GAME_TICK = 3;

    private static volatile boolean controlled;
    private static volatile boolean physicsRuns = true;
    private static volatile boolean userSynchronized;
    private static boolean wakePending;
    private static boolean warned;
    private static volatile PipelineAccess pipeline;
    private static volatile PhysicsLoopAccess loop;
    private static final Map<String, Method> GETTERS = new ConcurrentHashMap<>();

    private VsTickRate() {
    }

    /** From the mixin on VS's pipeline when one is made (each server start). */
    public static void pipelineMade(PipelineAccess made) {
        pipeline = made;
    }

    /** From the mixin on VS's physics loop when one is made. */
    public static void loopMade(PhysicsLoopAccess made) {
        loop = made;
    }

    /** A server was made: nothing held yet. */
    public static void serverStarting() {
        controlled = false;
        wakePending = false;
        physicsRuns = true;
    }

    /**
     * Server thread, at every loop iteration's head before the tick: {@code wanted} while the command holds the
     * clockwork, {@code runs} whether this tick's game elements run (a frozen tick: false; a step's tick: true).
     */
    public static void beginTick(boolean wanted, boolean runs) {
        physicsRuns = !wanted || runs;
        if (wanted) {
            if (!controlled && loop == null && !warned && net.camacraft.camafy.compat.ModPresence.isLoaded("valkyrienskies")) {
                warned = true;
                Camafy.LOGGER.warn("[camafy] /tick: Valkyrien Skies' physics isn't under the command's control (its pipeline wasn't patched: not VS 2.4.11?); ships sail on while the game is frozen");
            }
            controlled = true;
            wakePending = false;
        } else if (controlled) {
            controlled = false;
            wakePending = true; // VS reads the mode off this tick and its thread parks: wake it next iteration
        } else if (wakePending) {
            wakePending = false;
            wake();
        }
    }

    /** The server is stopping: hand VS an unsynchronized pipeline and a running thread, so its own shutdown path runs. */
    public static void serverStopping() {
        if (controlled || wakePending) {
            controlled = false;
            wakePending = false;
            PipelineAccess p = pipeline;
            if (p != null) p.camafy$leaveSynchronized();
            wake();
        }
        physicsRuns = true;
    }

    private static void wake() {
        PhysicsLoopAccess l = loop;
        if (l != null) l.camafy$wake();
    }

    /** VS's pipeline asking its config whether physics is synchronized: the user's answer, or yes while the command holds the clockwork. */
    /** Whether VS steps its physics inside the game tick now (the user's setting, or the tick command holding it). */
    public static boolean isSynchronized() {
        return userSynchronized || controlled;
    }

    public static boolean synchronizePhysics(Object physicsThreadSettings) {
        boolean user = Boolean.TRUE.equals(read(physicsThreadSettings, "getSynchronizePhysics", false));
        userSynchronized = user;
        return user || controlled;
    }

    /** VS asking how many physics ticks a game tick gets: the user's number, or three while the command holds an unsynchronized user's clockwork. */
    public static int physicsTicksPerGameTick(Object physicsThreadSettings) {
        Object user = read(physicsThreadSettings, "getPhysicsTicksPerGameTick", PHYSICS_TICKS_PER_GAME_TICK);
        int ticks = user instanceof Integer i ? i : PHYSICS_TICKS_PER_GAME_TICK;
        return controlled && !userSynchronized ? PHYSICS_TICKS_PER_GAME_TICK : Math.max(1, ticks);
    }

    /**
     * VS's physics loop about to simulate one tick. While the game's elements stand still nothing is simulated, but
     * the game frames the game thread queues every tick (new and deleted ships, terrain updates, teleports, the
     * forces of the tick: applying one replaces the last one's forces) are still taken and applied, as the physics
     * tick would first do: left queued, VS counts them, and from 800 (40 frozen seconds) it sleeps a second per
     * game tick ("Too many game frames in the game frame queue", the owner's main pack, 2026-10-27: "Can't keep up!
     * 34954ms"). The drain is VS 2.4.11's own frame application reached by reflection ({@code FN.b(FG)}, found by its
     * queue's element type); if that can't be set up the physics tick runs as normal, so the server never stalls.
     */
    public static void tickPhysics(PipelineAccess pipeline, double timeStep) {
        PhysicsWatch.begin();
        try {
            if (physicsRuns || !drainGameFrames(pipeline)) pipeline.camafy$tickPhysics(timeStep);
        } finally {
            PhysicsWatch.end();
        }
    }

    private static volatile boolean drainBroken;
    private static PipelineAccess drainPipeline;
    private static Object drainStage;
    private static java.util.Queue<?> drainQueue;
    private static Method drainApply;

    /** Applies every queued game frame to the physics stage without simulating; false when the stage can't be reached. */
    private static boolean drainGameFrames(PipelineAccess pipeline) {
        if (drainBroken) return false;
        try {
            if (drainPipeline != pipeline) {
                Object stage = null;
                for (java.lang.reflect.Field f : pipeline.getClass().getDeclaredFields()) {
                    if (f.getType().getName().equals("org.valkyrienskies.core.impl.shadow.FN")) {
                        f.setAccessible(true);
                        stage = f.get(pipeline);
                    }
                }
                if (stage == null) throw new IllegalStateException("no physics stage on the pipeline");
                java.util.Queue<?> queue = null;
                Class<?> frameType = null;
                for (java.lang.reflect.Field f : stage.getClass().getDeclaredFields()) {
                    if (!java.util.Queue.class.isAssignableFrom(f.getType())) continue;
                    if (f.getGenericType() instanceof java.lang.reflect.ParameterizedType p && p.getActualTypeArguments().length == 1
                            && p.getActualTypeArguments()[0] instanceof Class<?> element) {
                        f.setAccessible(true);
                        queue = (java.util.Queue<?>) f.get(stage);
                        frameType = element;
                    }
                }
                if (queue == null) throw new IllegalStateException("no game frame queue on the physics stage");
                // the stage's own drain loop calls its private frame method (a public one takes frames from outside)
                Method apply = null;
                for (Method m : stage.getClass().getDeclaredMethods()) {
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == frameType && m.getReturnType() == void.class
                            && java.lang.reflect.Modifier.isPrivate(m.getModifiers()) && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                        if (apply != null) throw new IllegalStateException("two private frame methods on the physics stage");
                        apply = m;
                    }
                }
                if (apply == null) throw new IllegalStateException("no frame method on the physics stage");
                apply.setAccessible(true);
                drainStage = stage;
                drainQueue = queue;
                drainApply = apply;
                drainPipeline = pipeline;
            }
            while (!drainQueue.isEmpty()) drainApply.invoke(drainStage, drainQueue.remove());
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            drainBroken = true;
            Camafy.LOGGER.warn("[camafy] /tick: can't take Valkyrien Skies' game frames while frozen ({}); its physics will run through a freeze instead", e.toString());
            return false;
        }
    }

    private static Object read(Object settings, String getter, Object fallback) {
        if (settings == null) return fallback;
        try {
            Method m = GETTERS.computeIfAbsent(settings.getClass().getName() + '#' + getter, k -> {
                try {
                    return settings.getClass().getMethod(getter);
                } catch (NoSuchMethodException e) {
                    throw new IllegalStateException(e);
                }
            });
            return m.invoke(settings);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return fallback;
        }
    }
}
