package net.camacraft.camafy.compat.vs.impl;

/**
 * Implemented on every entity by Camafy's {@code EntityShipStandMixin}: judges, now, what Valkyrien Skies 2.4.11 wrote
 * about the ship the entity stands on since the move began ({@link ShipCarryVs#afterStand}). Called from the point in
 * {@code Entity.move} where VS ends the move early (a horizontal collision: VS's {@code redirectSetVelocity} cancels the
 * rest of the move there, so the move's own end, where the stand is otherwise judged, is never reached).
 */
public interface ShipStandJudge {
    void camafy$judgeStandNow();
}
