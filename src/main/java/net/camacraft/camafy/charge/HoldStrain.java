package net.camacraft.camafy.charge;

import net.camacraft.camafy.util.anim.Easing;

/**
 * How unsteady a held charge has become: {@code 0} while the hold is fresh, rising to {@code 1}
 * the longer it is kept up, the way a drawn spear starts to shake once it has been held out too
 * long. It is the shared "held too long" mechanic of Better Toss's throws and Nice Catch's casts:
 * the hand or rod trembles by it ({@code client.charge.HandTremor}) and the release loses aim by
 * it ({@link AimScatter}).
 *
 * <ul>
 *   <li>Up to {@link #steadyTicks} of holding the strain is exactly 0: a charge released in time
 *       is perfectly steady.</li>
 *   <li>From there it rises along a smoothstep, so the tremble creeps in rather than switching
 *       on, and reaches 1 at {@link #shakyTicks}.</li>
 *   <li>Beyond that it stays at 1. How much tremble and spread 1 means is the caller's.</li>
 * </ul>
 * The default, 40 and 100 ticks, keeps the first sweep of a 30-tick charge bar steady and makes
 * the second one (4.5 s in) clearly shaky.
 *
 * <p>Pure arithmetic, safe on both sides. A mod that times the hold on the server (Better Toss)
 * and one that lets the client report it (Nice Catch) read the same curve, so what the player
 * sees trembling is what the server scatters.
 */
public record HoldStrain(int steadyTicks, int shakyTicks) {
    public static final int DEFAULT_STEADY_TICKS = 40;
    public static final int DEFAULT_SHAKY_TICKS = 100;
    /** Steady for two seconds, full tremble at five. */
    public static final HoldStrain DEFAULT = new HoldStrain(DEFAULT_STEADY_TICKS, DEFAULT_SHAKY_TICKS);

    /** A negative steady time counts as 0, and a shaky time before it as the steady time (a step). */
    public HoldStrain {
        steadyTicks = Math.max(0, steadyTicks);
        shakyTicks = Math.max(steadyTicks, shakyTicks);
    }

    /** The strain after {@code holdTicks} of holding (partial ticks welcome), 0 to 1. */
    public float at(double holdTicks) {
        return at(holdTicks, steadyTicks, shakyTicks);
    }

    /**
     * The strain after {@code holdTicks} for a steady window and full-tremble time given
     * directly, for callers that read both from a config on every call.
     */
    public static float at(double holdTicks, int steadyTicks, int shakyTicks) {
        int steady = Math.max(0, steadyTicks);
        if (!(holdTicks > steady)) return 0.0F; // also NaN
        int shaky = Math.max(steady, shakyTicks);
        if (holdTicks >= shaky) return 1.0F;
        return (float) Easing.smoothstep(steady, shaky, holdTicks);
    }
}
