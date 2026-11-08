package net.camacraft.camafy.compat.vs;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.impl.VmodHolds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;

import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Writes down in the log when a ship starts turning far faster than anything flown does. A ship was seen in VS Genesis' space
 * at 328 rad/s, stopped dead a few blocks from where it arrived, and no flight tried in the harness gave more than 17: a ship
 * through the exit at 473 m/s keeps its spin exactly, air at that speed lifts a small spin to about 7 rad/s and no further, and
 * the physgun's hold can't pass 16. So this records the moment it happens: the speed and spin a quarter of a second before
 * and at that moment, the ship's scale, whether it was static and whether a physgun held it, and a line for each Genesis
 * travel. Four times a second, reading two numbers per loaded ship; a line only on crossing {@value #SPIN} rad/s and on each
 * doubling after. It changes nothing in the game. {@code -Dcamafy.shipSpinWatch=false} turns it off. Since 0.1.78.
 */
public final class ShipSpinWatch {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.shipSpinWatch"));
    private static final int PERIOD = 5;
    /** Above any flight: the physgun's hold tops out at 16 rad/s. */
    private static final double SPIN = 30.0;
    /** Per level: ship id -> its spin and speed at the last look, and the spin last logged. */
    private static final Map<Level, Long2ObjectOpenHashMap<double[]>> LAST = new WeakHashMap<>();

    private ShipSpinWatch() {
    }

    static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (FORCED_OFF || event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || level.getGameTime() % PERIOD != 0 || !Ships.available()) return;
        Long2ObjectOpenHashMap<double[]> known = LAST.computeIfAbsent(level, l -> new Long2ObjectOpenHashMap<>());
        Long2ObjectOpenHashMap<double[]> seen = new Long2ObjectOpenHashMap<>(known.size() + 4);
        Ships.forEachLoaded(level, ship -> {
            double spin = ship.angularVelocity().length(), speed = ship.velocity().length();
            double[] was = known.get(ship.id());
            double logged = was == null ? 0.0 : was[2];
            if (spin >= SPIN && spin >= logged * 2.0) {
                Vec3 at = ship.position();
                Camafy.LOGGER.warn(String.format(Locale.ROOT, "[Camafy] ship %d in %s is turning at %.1f rad/s (%.1f a quarter of a second ago), "
                                + "moving %.2f m/s (%.2f then), at %.1f %.1f %.1f, scale %.4f, static %b, held by a physgun %b",
                        ship.id(), level.dimension().location(), spin, was == null ? -1.0 : was[0], speed, was == null ? -1.0 : was[1],
                        at.x, at.y, at.z, ship.scale(), ship.isStatic(), VmodHolds.holding(ship.id())));
                for (String line : net.camacraft.camafy.compat.vs.impl.SpinTrace.dump(level, ship.id())) Camafy.LOGGER.info(line);
                logged = spin;
            } else if (spin < SPIN / 2.0) {
                logged = 0.0;
            }
            seen.put(ship.id(), new double[]{spin, speed, logged});
        });
        LAST.put(level, seen);
    }

    /** One ship of a Genesis travel: what it carries across (m/s and rad/s, as Genesis gives them to the new world). */
    public static void travels(long shipId, double speed, double spin) {
        if (FORCED_OFF) return;
        Camafy.LOGGER.info(String.format(Locale.ROOT, "[Camafy] ship %d travels with VS Genesis: arrives moving %.2f m/s, turning at %.3f rad/s",
                shipId, speed, spin));
    }

    static void onLevelUnload(LevelEvent.Unload event) {
        LAST.remove(event.getLevel());
    }

    static void onServerStopped(ServerStoppedEvent event) {
        LAST.clear();
    }
}
