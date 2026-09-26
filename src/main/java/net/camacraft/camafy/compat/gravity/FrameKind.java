package net.camacraft.camafy.compat.gravity;

/**
 * Which of a gravity mod's frames a question is about. Gravity Unbound keeps three, and the
 * word "physics" meant two different ones depending on who was asking: Gravity Unbound's API
 * javadoc gives it to the cardinal frame ({@code isGravityDefault}), while its capability's
 * javadoc and MKW gave it to the continuous frame ({@code isAimDefault}). These names say what
 * each frame is FOR, so a caller picks by purpose instead of by a word that changed meaning.
 *
 * <p>The defaults nest: RENDER default implies MOVEMENT default implies PHYSICS default. Not
 * the other way round: over a gravity core the cardinal stays DOWN across a whole 45 degree
 * cone while the MOVEMENT frame is already tilted, and the RENDER frame keeps easing for a few
 * ticks after MOVEMENT has settled.
 */
public enum FrameKind {
    /**
     * The cardinal frame, snapped to one of the six directions: what block collision and
     * bounding boxes use. Gravity Unbound: {@code getGravityRotation} /
     * {@code isGravityDefault}. Rarely what a movement mod wants.
     */
    PHYSICS,
    /**
     * The continuous frame the entity moves, looks and (as a capsule) collides in, and so the
     * "which way is up" for falls, impacts, wall probes and vertical speed. Gravity Unbound:
     * {@code getAimRotation} / {@code isAimDefault}; its capability calls this gate the physics
     * gate. It is the frame {@code Entity.move} turns velocity through, except for the cases
     * {@link Gravity#movementToWorld} handles (projectiles, settled non-players), so convert
     * {@code deltaMovement} with that, not with this frame.
     */
    MOVEMENT,
    /**
     * MOVEMENT interpolated to the partial tick, plus any ship-attachment smoothing: the frame
     * the model, nametag and camera are drawn in. Gravity Unbound: {@code getRenderRotation(pt)}
     * / {@code isRenderDefault}. Only meaningful on the client; it eases out a few ticks after
     * MOVEMENT, so never convert velocities through it.
     */
    RENDER
}
