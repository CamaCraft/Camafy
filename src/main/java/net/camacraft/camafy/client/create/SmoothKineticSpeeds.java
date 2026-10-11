package net.camacraft.camafy.client.create;

import dev.engine_room.flywheel.backend.mixin.LevelRendererAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;

/**
 * Create's turning parts keep their angle when their network's speed changes ({@code render.smoothKineticSpeedChanges}
 * in {@code camafy-client.toml}; Create 6.0.x with Flywheel's backend on, {@code mixin.client.create}).
 *
 * <p>Create draws a shaft, a gear or a cog at {@code offset + t * v} degrees ({@code t}: Flywheel's
 * {@code flw_renderSeconds}, seconds since the client started; {@code v}: the part's speed, degrees a second). A new
 * speed therefore turns every part of the network to an unrelated angle at once: a visible twitch whenever a motor is
 * scrolled or a real flywheel ({@code compat.create.CreateFlywheels}) retunes the network it drives as it slows.</p>
 *
 * <p>Every part of a network turns at the network's speed times its own fixed ratio, so one number per network keeps
 * them all: a shift {@code s} (seconds) added to each part's offset as {@code s * v}. When the network's speeds change by
 * the factor {@code q} at time {@code t}, {@code s' = s / q + t (1 / q - 1)} keeps every part's angle where it was, and
 * parts that are loaded later take the same shift, so meshing gears keep meshing. A speed to or from rest (a stop, an
 * overstress) is left as Create draws it, and so is the fallback renderer without Flywheel. Visual only.</p>
 */
public final class SmoothKineticSpeeds {

    private static final String FORCED = System.getProperty("camafy.smoothKineticSpeedChanges");
    /** Updates of one network's parts at most this many ticks apart, with the same factor, are one change. */
    private static final int SAME_CHANGE_TICKS = 2;

    /** Per network id: its shift and its latest change. */
    private static final Long2ObjectOpenHashMap<Shift> SHIFTS = new Long2ObjectOpenHashMap<>();
    private static WeakReference<Level> shiftsLevel = new WeakReference<>(null);

    private static final class Shift {
        double seconds;
        long changedAt = Long.MIN_VALUE;
        double factor = Double.NaN;
    }

    private SmoothKineticSpeeds() {
    }

    /** Whether speed changes keep the parts' angles (the client switch, or {@code -Dcamafy.smoothKineticSpeedChanges}). */
    public static boolean on() {
        if (FORCED != null && !FORCED.isBlank()) return Boolean.parseBoolean(FORCED.trim());
        return CamafyClientConfig.smoothKineticSpeedChanges();
    }

    /** A part of {@code network} went from {@code before} to {@code after} RPM on this client (its data arrived). */
    public static void speedChanged(Level level, @Nullable Long network, float before, float after) {
        if (network == null || before == after || before == 0.0f || after == 0.0f || !on()) return;
        Shift shift = shifts(level).computeIfAbsent(network.longValue(), k -> new Shift());
        double q = (double) after / before;
        long tick = level.getGameTime();
        if (Math.abs(tick - shift.changedAt) <= SAME_CHANGE_TICKS && Math.abs(q - shift.factor) < 1.0E-4) return;
        double t = renderSecondsAtNextTick();
        shift.seconds = shift.seconds / q + t * (1.0 / q - 1.0);
        shift.changedAt = tick;
        shift.factor = q;
    }

    /** The degrees to add to a part of {@code network} drawn turning at {@code degreesPerSecond}. */
    public static float phase(Level level, @Nullable Long network, float degreesPerSecond) {
        if (network == null || degreesPerSecond == 0.0f || !on()) return 0.0f;
        Shift shift = shifts(level).get(network.longValue());
        if (shift == null || shift.seconds == 0.0) return 0.0f;
        return (float) ((shift.seconds * degreesPerSecond) % 360.0);
    }

    private static Long2ObjectOpenHashMap<Shift> shifts(Level level) {
        if (shiftsLevel.get() != level) {
            SHIFTS.clear();
            shiftsLevel = new WeakReference<>(level);
        }
        return SHIFTS;
    }

    /** Flywheel's render time (seconds) at the next tick boundary: where the old and the new speed meet. */
    private static double renderSecondsAtNextTick() {
        if (Minecraft.getInstance().levelRenderer instanceof LevelRendererAccessor accessor) {
            return (accessor.flywheel$getTicks() + 1) / 20.0;
        }
        return 0.0;
    }
}
