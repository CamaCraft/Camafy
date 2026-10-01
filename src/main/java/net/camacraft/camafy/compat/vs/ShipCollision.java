package net.camacraft.camafy.compat.vs;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * One ship's collision during the last game tick as Valkyrien Skies' physics reported it, with
 * terrain ({@link #other} null) or with another ship. From {@link ShipCollisions#thisTick}, which
 * explains how these are gathered and what VS does and doesn't guarantee about them.
 *
 * <p>A ship-to-ship hit comes twice, once from each side ({@code ship} and {@code other}
 * swapped, normals reversed), so a handler only ever reasons about "its" ship.
 *
 * @param ship     the ship this record is about
 * @param other    the ship it hit, or null for terrain
 * @param started  whether a contact of this pair began during the tick (VS's collision-start
 *                 event) rather than only continuing. VS reports this per contact point, so a
 *                 ship already resting on terrain "starts" again when its bow meets a hill.
 * @param contacts at most 8, largest {@link Contact#approachMps} first; never empty when it
 *                 comes from {@link ShipCollisions}
 */
public record ShipCollision(ShipRef ship, @Nullable ShipRef other, boolean started, List<Contact> contacts) {
    public ShipCollision {
        Objects.requireNonNull(ship, "ship");
        contacts = List.copyOf(contacts);
    }

    /**
     * One contact point.
     *
     * @param point       where the surfaces touch, world space
     * @param normal      unit, pointing from {@code other} (or the terrain) toward {@code ship}:
     *                    the way the ship is pushed out, the reverse of the way it hit
     * @param approachMps closing speed along the normal, m/s: positive while the two move into
     *                    each other, negative while they part. The same for both sides of a pair.
     *                    VS measures it after its solver has acted on the contact, so a hard crash
     *                    often reads as two bodies already parting: see {@code approachBeforeMps}.
     * @param separation  gap between the surfaces, metres; negative while they overlap
     * @param approachBeforeMps the same closing speed at the start of the physics step that
     *                    reported the contact (or of the step before, whichever is faster), from
     *                    each body's own motion then: how fast the two met, before the solver
     *                    pushed them apart, however late the server sees the frames. NaN when not
     *                    known (Camafy's own fallback detection, or a ship whose step Camafy didn't
     *                    record). Since 0.1.18.
     */
    public record Contact(Vec3 point, Vec3 normal, double approachMps, double separation, double approachBeforeMps) {
        public Contact {
            Objects.requireNonNull(point, "point");
            Objects.requireNonNull(normal, "normal");
        }

        /** A contact whose speed before the solver isn't known. */
        public Contact(Vec3 point, Vec3 normal, double approachMps, double separation) {
            this(point, normal, approachMps, separation, Double.NaN);
        }

        /** The faster of {@link #approachMps} and {@link #approachBeforeMps} (the first alone when the second isn't known). */
        public double metMps() {
            return Double.isNaN(approachBeforeMps) ? approachMps : Math.max(approachMps, approachBeforeMps);
        }
    }

    /** Whether the ship hit terrain rather than another ship. */
    public boolean isTerrain() {
        return other == null;
    }
}
