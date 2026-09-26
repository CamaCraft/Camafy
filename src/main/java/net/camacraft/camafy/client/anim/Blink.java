package net.camacraft.camafy.client.anim;

/**
 * An on/off flash driven by a tick counter: on for the first {@code onTicks} of every
 * {@code periodTicks}. Negative tick counts read as on.
 *
 * <p>The two hint flashes the mods used, written this way:
 * <ul>
 *   <li>Better Toss, hidden when {@code (tickCount / 10) % 4 == 3}: {@code new Blink(40, 30)}</li>
 *   <li>Nice Catch, hidden when {@code ticks / 6 % 2 == 1}: {@code new Blink(12, 6)}</li>
 * </ul>
 */
public record Blink(int periodTicks, int onTicks) {
    public Blink {
        if (periodTicks <= 0) throw new IllegalArgumentException("periodTicks must be positive: " + periodTicks);
    }

    public boolean on(int ticks) {
        return ticks % periodTicks < onTicks;
    }
}
