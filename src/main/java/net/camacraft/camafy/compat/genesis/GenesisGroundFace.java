package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.lang.reflect.Method;

/**
 * Which face of a VS Genesis planet its world lies on ({@code genesis.groundFaceAgrees}). A body's turn on its world's
 * camera, {@code cameraRotationFromNorthPole}, takes the sky's up to the body's -Z, so the sky above a world, its day and
 * night and every event in it belong to the -Z face: that is the face turned to the star at noon. Two other places use
 * the same turn the other way round: the planet drawn below the camera shows the +Z face, and a ship leaving the planet
 * comes out over +Z. So what lay under a climbing ship was a different continent from the one it was over in space, and a
 * ship that left at noon came out on the night side.
 *
 * <p>All of it is put on -Z, where the sky already is: the planet below is drawn turned the other way
 * ({@code client.genesis.PlanetBelowFaceMixin}, which also puts Genesis' eclipse shadows, worked out on the body's own faces,
 * on the lit face they belong to) and the ship's way out is turned over ({@code GenesisExitFaceMixin}). Coming back
 * needs nothing: Genesis lands a ship from whichever side it arrives.
 */
public final class GenesisGroundFace {
    private static Method positionOf;

    private GenesisGroundFace() {
    }

    /** Genesis' place for a ship leaving, over +Z of the body: the same distance over -Z. */
    public static Vector3d exitPlace(Object vantage, Vector3d genesisPlace) {
        try {
            if (positionOf == null) positionOf = vantage.getClass().getMethod("getPosition");
            Vector3dc centre = (Vector3dc) positionOf.invoke(vantage);
            return new Vector3d(centre).mul(2.0).sub(genesisPlace);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] VS Genesis' way out of a planet couldn't be turned over ({})", e.toString());
            return genesisPlace;
        }
    }

    /** Genesis' turn for a ship leaving: half a turn about the body's X axis, so that the ship's up is the -Z face's. */
    public static Quaterniondc exitTurn(Quaterniondc genesisTurn) {
        return new Quaterniond(genesisTurn).rotateX(Math.PI);
    }

    /** A body's turn on the planet below, the other way round. */
    public static Quaterniondc belowTurn(Quaterniondc genesisTurn) {
        return genesisTurn.conjugate(new Quaterniond());
    }
}
