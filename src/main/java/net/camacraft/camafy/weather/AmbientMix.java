package net.camacraft.camafy.weather;

/**
 * The rule the client mixes weather loops by ({@code client.weather.ClientWeatherHooks}): one loop
 * per weather type, at the type's strongest cell's loudness around the listener, and all of them
 * together never louder than a budget. Pure arithmetic, here so a server-side test can check it.
 *
 * @since 0.1.16
 */
public final class AmbientMix {
    private AmbientMix() {}

    /**
     * The factor every loop is scaled by so that {@code totalWeighted} (the sum of each loop's target
     * times its base volume, in units of one loop at full volume) stays within {@code budget}: 1 while
     * it does, {@code budget / totalWeighted} once it doesn't.
     */
    public static float budgetScale(double totalWeighted, double budget) {
        if (!(budget > 0.0) || !(totalWeighted > budget)) return 1.0F;
        return (float) (budget / totalWeighted);
    }
}
