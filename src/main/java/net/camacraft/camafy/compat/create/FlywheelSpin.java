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

    /** Becomes its network's source at its own spin if nothing else drives it ({@link CreateFlywheels#takeOverPending}). */
    void camafy$takeOver();

    /**
     * Stops driving its network because a source turning the other way met it (instead of Create's speed-conflict pop):
     * that source takes the wheel over, which then brakes and spins up the other way. It doesn't drive again by itself
     * for a second.
     */
    void camafy$yield();
}
