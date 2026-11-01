package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A ship let go of after being held static wakes in the physics engine ({@code valkyrienSkies.wakeUnfrozenShips}).
 * The owner's report: ships pasted with VMod's toolgun "are set static or frozen until I interact with them via the
 * physgun".
 *
 * <p><b>Cause.</b> Valkyrien Skies 2.4.11's physics puts a body at rest to sleep and leaves a sleeping body alone until
 * something pushes it. A static ship is a body at rest, and turning it back to a moving one doesn't wake it: VMod
 * pastes every ship static, sets it moving ten ticks later, and a pasted ship in the air stayed hanging there asleep
 * until the physgun's grab pushed it (the pack harness saw the same with its own rafts and nudged them by hand). Any
 * other mod that freezes and unfreezes ships hits it too.
 *
 * <p><b>Fix.</b> Every tick each level's loaded ships are looked at; the tick a ship goes from static to moving it is
 * given the smallest push (a change of speed of {@value #NUDGE_MPS} m/s down), and the same push back up the next tick,
 * so it ends where it would have been: awake, and moving only as it should.
 *
 * <p><b>At rest</b> (0.1.63, {@code valkyrienSkies.unfrozenShipsStartAtRest}): VS 2.4.11 keeps a static ship's speed and
 * spin and hands them back the moment it moves again (harness {@code spacespin_tumble}: a raft tumbling at 1.486 rad/s
 * in VS Genesis' space, held static two seconds as VMod's physgun freezes, came back at 1.486). The owner, 2026-10-29:
 * "Even if I grab the ship with a physgun from vmod and freeze it in place, then let it go, it still starts
 * uncontrollably spinning quickly after." A ship that was static for {@value #REST_AFTER_STATIC_TICKS} ticks or more
 * now has all its motion taken out on the physics step it moves again, and the next ({@link ShipForces#stop}); a
 * shorter hold (a mod's own teleport or paste) keeps VS's behaviour. {@code -Dcamafy.unfrozenShipsStartAtRest=false},
 * read live, for the harness's A/B.
 *
 * @since 0.1.36
 */
public final class ShipWake {
    /** The push (m/s) that wakes a ship, and is taken back the next tick. */
    public static final double NUDGE_MPS = 0.02;
    /** Per level: ship id -> 1 static, 2 moving, 3 moving and owed its push back. */
    private static final Map<Level, Long2ByteOpenHashMap> STATE = new WeakHashMap<>();
    /** Ticks a ship must have been static for to start at rest when let go (half a second). @since 0.1.63 */
    public static final int REST_AFTER_STATIC_TICKS = 10;
    /** Per level: ship id -> game ticks it has been static in a row. */
    private static final Map<Level, Long2IntOpenHashMap> STATIC_TICKS = new WeakHashMap<>();
    private static volatile int stopped;
    /** -Dcamafy.wakeUnfrozenShips=false turns it off for a run (the harness's before/after). */
    private static volatile boolean forcedOff = "false".equalsIgnoreCase(System.getProperty("camafy.wakeUnfrozenShips"));
    private static volatile int woken;

    private ShipWake() {}

    public static boolean enabled() {
        return !forcedOff && Ships.available() && CamafyConfig.wakeUnfrozenShips();
    }

    public static void forceOff(boolean off) {
        forcedOff = off;
    }

    /** Ships woken so far (for the harness). */
    public static int wokenCount() {
        return woken;
    }

    /** Ships let go of at rest so far (for the harness). @since 0.1.63 */
    public static int stoppedCount() {
        return stopped;
    }

    /** {@code valkyrienSkies.unfrozenShipsStartAtRest}, unless {@code -Dcamafy.unfrozenShipsStartAtRest=false} (read live). */
    public static boolean startAtRest() {
        return !"false".equalsIgnoreCase(System.getProperty("camafy.unfrozenShipsStartAtRest")) && CamafyConfig.unfrozenShipsStartAtRest();
    }

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        boolean wake = enabled();
        boolean rest = Ships.available() && startAtRest();
        if (!wake && !rest) return;
        if (!net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) return; // frozen (/tick)
        Long2ByteOpenHashMap known = STATE.computeIfAbsent(level, l -> new Long2ByteOpenHashMap());
        Long2ByteOpenHashMap seen = new Long2ByteOpenHashMap(known.size() + 4);
        Long2IntOpenHashMap held = STATIC_TICKS.computeIfAbsent(level, l -> new Long2IntOpenHashMap());
        Long2IntOpenHashMap heldNow = new Long2IntOpenHashMap();
        Ships.forEachLoaded(level, ship -> {
            long id = ship.id();
            byte was = known.get(id);
            boolean isStatic = ship.isStatic();
            byte now;
            if (isStatic) {
                now = 1;
                heldNow.put(id, Math.min(held.get(id) + 1, 1 << 20));
            } else if (was == 1) {
                if (rest && held.get(id) >= REST_AFTER_STATIC_TICKS && ShipForces.stop(level, id)) stopped++;
                if (wake) {
                    push(level, ship, -NUDGE_MPS);
                    woken++;
                    now = 3;
                } else {
                    now = 2;
                }
            } else if (was == 3) {
                push(level, ship, NUDGE_MPS);
                now = 2;
            } else {
                now = 2;
            }
            seen.put(id, now);
        });
        STATE.put(level, seen);
        STATIC_TICKS.put(level, heldNow);
    }

    private static void push(ServerLevel level, ShipRef ship, double dv) {
        double mass = ship.physicalMass(); // the mass physics moves (a scaled ship's, scaled)
        if (!(mass > 0.0) || !Double.isFinite(mass)) return;
        ShipForces.applyImpulse(level, ship.id(), new Vec3(0.0, dv * mass, 0.0), null);
    }

    static void onLevelUnload(LevelEvent.Unload event) {
        STATE.remove(event.getLevel());
        STATIC_TICKS.remove(event.getLevel());
    }

    static void onServerStopped(ServerStoppedEvent event) {
        STATE.clear();
        STATIC_TICKS.clear();
    }
}
