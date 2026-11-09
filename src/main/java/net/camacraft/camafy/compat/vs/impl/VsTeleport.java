package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.minecraft.server.MinecraftServer;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.mod.api.ValkyrienSkies;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * VS's own ship teleport, as {@code /vs teleport} and {@code /vs scale} use it: a new position, orientation, motion and
 * scale for a server ship in one step. Its data class lives in VS's internal code with Kotlin default arguments, so it is
 * reached by reflection, resolved once. Since 0.1.83.
 */
final class VsTeleport {
    private static Constructor<?> ctor;
    private static Method teleportShip;
    private static boolean failed;

    private VsTeleport() {}

    static synchronized boolean teleport(MinecraftServer server, ServerShip ship, Vector3dc position, Quaterniondc rotation,
                                         Vector3dc velocity, Vector3dc omega, double scale) {
        if (failed) return false;
        try {
            Object world = ValkyrienSkies.api().getServerShipWorld(server);
            if (ctor == null) {
                Class<?> dataClass = Class.forName("org.valkyrienskies.core.impl.game.ShipTeleportDataImpl");
                Class<?> marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker");
                ctor = dataClass.getConstructor(Vector3dc.class, Quaterniondc.class, Vector3dc.class, Vector3dc.class, String.class, Double.class,
                        Vector3dc.class, int.class, marker);
                for (Method m : world.getClass().getMethods()) {
                    if (m.getName().equals("teleportShip") && m.getParameterCount() == 2) {
                        teleportShip = m;
                        break;
                    }
                }
                if (teleportShip == null) throw new NoSuchMethodException("teleportShip");
            }
            Object data = ctor.newInstance(position, rotation, velocity, omega, ship.getChunkClaimDimension(), scale, null, 1 << 6, null);
            teleportShip.invoke(world, ship, data);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            Camafy.LOGGER.warn("[Camafy] VS's ship teleport isn't reachable in this build; ships can't be scaled by paths: {}", e.toString());
            return false;
        }
    }
}
