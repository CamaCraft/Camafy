package net.camacraft.camafy.compat.create;

/**
 * What Camafy adds to Create's flywheel block entity ({@code mixin.create.FlywheelBlockEntityMixin}): its own spin, kept
 * on the server and synced to clients ({@link CreateFlywheels}).
 */
public interface FlywheelSpin {

    /** The wheel's own spin (RPM, signed, Create's sign for its axis): on the server its state, on a client what it draws. */
    double camafy$spin();

    /** Sets the wheel's spin (RPM) without touching its network (game tests). */
    void camafy$setSpin(double rpm);

    /** The speed it drives its network at while it is the network's source (coasting), 0 while it isn't. */
    float camafy$drivingSpeed();

    /** The stress impact (SU per RPM) it puts on its network now: positive while being spun up, negative while giving. */
    float camafy$impact();

    /**
     * Whether it turns with its shaft (locked to what drives it: a motor's network, or the flywheel that drives its
     * network). A locked wheel's energy and load are its network's: the driving flywheel slows them all as one.
     */
    default boolean camafy$locked() {
        return false;
    }

    /**
     * The speed its far side turns at (Create's speed, signed as its shaft's) while it is driven and
     * {@link CreateFlywheels#farSideFollows}: its own spin in steps, its shaft's once locked, 0 while it hasn't started
     * (nothing on its far side turns then). While it drives its network itself, its driving speed.
     */
    default float camafy$outSpeed() {
        return 0.0f;
    }

    /** Sets {@link #camafy$outSpeed()} (a locked wheel retuned with the line that turns it: its far side with its shaft). */
    default void camafy$setOutSpeed(float out) {
    }

    /**
     * What a speed on its far side is multiplied by to give the speed it would have if no flywheel up the line lagged
     * (its own shaft's speed over its far side's, times the same for the wheel before it): the speed a wheel further down
     * would be driven at by the input, against which it resists being spun up.
     */
    default double camafy$unsplitFactor() {
        return 1.0;
    }

    /**
     * What the server last sent its clients (server side): the spin they draw and the rate per tick they draw on by,
     * and the game time it went out. @since 0.1.43
     */
    default double[] camafy$sentToClients() {
        return new double[]{0.0, 0.0, 0.0};
    }

    /**
     * Forgets the stress impact it put on the network it was just cleared from (a motor's line spinning it up): the line a
     * flywheel takes over must not count it, or it overstresses for the tick of the takeover. @since 0.1.43
     */
    default void camafy$resetImpact() {
    }

    /** Becomes its network's source at its own spin if nothing else drives it ({@link CreateFlywheels#takeOverPending}). */
    void camafy$takeOver();

    /**
     * Stops driving its network because a source turning the other way met it (instead of Create's speed-conflict pop):
     * that source takes the wheel over, which then brakes and spins up the other way. It doesn't drive again by itself
     * for a second.
     */
    void camafy$yield();
}
