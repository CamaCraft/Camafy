package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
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
 * @since 0.1.36
 */
public final class ShipWake {
    /** The push (m/s) that wakes a ship, and is taken back the next tick. */
    public static final double NUDGE_MPS = 0.02;
    /** Per level: ship id -> 1 static, 2 moving, 3 moving and owed its push back. */
    private static final Map<Level, Long2ByteOpenHashMap> STATE = new WeakHashMap<>();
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

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level) || !enabled()) return;
        Long2ByteOpenHashMap known = STATE.computeIfAbsent(level, l -> new Long2ByteOpenHashMap());
        Long2ByteOpenHashMap seen = new Long2ByteOpenHashMap(known.size() + 4);
        Ships.forEachLoaded(level, ship -> {
            long id = ship.id();
            byte was = known.get(id);
            boolean isStatic = ship.isStatic();
            byte now;
            if (isStatic) {
                now = 1;
            } else if (was == 1) {
                push(level, ship, -NUDGE_MPS);
                woken++;
                now = 3;
            } else if (was == 3) {
                push(level, ship, NUDGE_MPS);
                now = 2;
            } else {
                now = 2;
            }
            seen.put(id, now);
        });
        STATE.put(level, seen);
    }

    private static void push(ServerLevel level, ShipRef ship, double dv) {
        double mass = ship.physicalMass(); // the mass physics moves (a scaled ship's, scaled)
        if (!(mass > 0.0) || !Double.isFinite(mass)) return;
        ShipForces.applyImpulse(level, ship.id(), new Vec3(0.0, dv * mass, 0.0), null);
    }

    static void onLevelUnload(LevelEvent.Unload event) {
        STATE.remove(event.getLevel());
    }

    static void onServerStopped(ServerStoppedEvent event) {
        STATE.clear();
    }
}
