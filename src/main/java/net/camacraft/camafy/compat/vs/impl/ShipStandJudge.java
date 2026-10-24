package net.camacraft.camafy.compat.vs.impl;

/**
 * Implemented on every entity by Camafy's {@code EntityShipStandMixin}: judges, now, what Valkyrien Skies 2.4.11 wrote
 * about the ship the entity stands on since the move began ({@link ShipCarryVs#afterStand}). Called from the point in
 * {@code Entity.move} where VS ends the move early (a horizontal collision: VS's {@code redirectSetVelocity} cancels the
 * rest of the move there, so the move's own end, where the stand is otherwise judged, is never reached).
 *
 * <p>Since 0.1.43 it also holds the turn a body keeps after a turning ship let go of it ({@link ShipCarryVs#startSpin}):
 * the yaw the ship added each tick while it carried the body, and how many ticks of it are left.
 */
public interface ShipStandJudge {
    void camafy$judgeStandNow();

    /** The yaw (degrees a tick) a released body still turns by; 0 when it keeps no turn. */
    double camafy$spinRate();

    /** Ticks of that turn left ({@code Integer.MAX_VALUE}: until it lands); 0 when it keeps no turn. */
    int camafy$spinLeft();

    void camafy$setSpin(double degreesPerTick, int ticksLeft);

    /** The yaw VS turned the body by in its last carried ticks, smoothed (degrees a tick; NaN when not carried). */
    double camafy$carryYawAvg();

    void camafy$setCarryYawAvg(double degreesPerTick);
}
