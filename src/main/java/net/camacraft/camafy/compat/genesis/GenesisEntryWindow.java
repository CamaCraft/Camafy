package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.minecraft.core.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.lang.reflect.Method;

/**
 * Where a traveller comes down out of VS Genesis' space ({@code genesis.entryMatchesTheView}). Genesis brings a ship in when
 * it touches a body and puts it at its atmosphere entry height (1440). From there the planet below looks far smaller than the
 * body did from touching distance: it is a cube of half size the render distance whose nearest face is {@code y / 16 + 32}
 * blocks under the camera, so arriving threw the camera back from a wall of planet to a planet with sky round it.
 *
 * <p>So a traveller comes in at the height over the body at which the body looks as the planet below will on arrival: half its
 * size times {@code (entryHeight / 16 + 32) / renderDistance}; about 0.95 half sizes at 8 chunks, which puts 46 blocks of space
 * between a ship and Earth. The render distance is the server's view distance, which is the client's in single player and its
 * limit on a server: a client set lower sees the planet a little larger on arrival. It is kept inside the distance a ship
 * leaving arrives at ({@code size / 2 + 20} over the face), so a ship that has just left isn't taken straight back. Ships through
 * {@code mixin.genesis.GenesisEntryWindowMixin}, what travels alone through {@link BodyLanding}.
 * {@code -Dcamafy.genesisEntryWindow=false} forces it off for a run. Since 0.1.78.
 *
 * <p>Since 0.1.166, with Space Events 0.1.11 or newer: that mod draws the planet below as the ground itself, a face as wide
 * as makes it look, from the height ships leave at, as the body does from where they arrive ({@code size / 2 + 20} over
 * it). Seen from the entry height that face looks as the body does from {@code (size / 2 + 20) * (entry - sea) / (exit - sea)}
 * over it, whatever the render distance: 47 blocks over Earth with Genesis' heights.</p>
 */
public final class GenesisEntryWindow {
    private static final boolean FORCED_OFF = "false".equalsIgnoreCase(System.getProperty("camafy.genesisEntryWindow"));
    /** Genesis' gap between the camera and the planet below, beside {@code y / 16}. */
    private static final double BELOW_GAP = 32.0;
    /** Genesis' distance past a body's whole size at which a ship leaving arrives. */
    private static final double EXIT_GAP = 20.0;
    /** The share of the way out, over the face, this may reach. */
    private static final double SHARE_OF_THE_WAY_OUT = 0.8;

    private static volatile Method obbOf, actualSize, fromShip, distanceTo, shipToWorld;
    private static volatile boolean broken;

    private GenesisEntryWindow() {
    }

    private static final double SEA = 63.0;
    private static volatile Boolean ground;

    /** Whether the clients draw the planet below as the ground: Space Events from 0.1.11 on (it is on both sides). */
    private static boolean planetIsTheGround() {
        Boolean known = ground;
        if (known != null) return known;
        boolean is = net.minecraftforge.fml.ModList.get().getModContainerById("spaceevents")
                .map(c -> c.getModInfo().getVersion().compareTo(new org.apache.maven.artifact.versioning.DefaultArtifactVersion("0.1.11")) >= 0).orElse(false);
        ground = is;
        return is;
    }

    private static double exitHeight() {
        try {
            return ((Number) Class.forName("shipwrights.genesis.config.GenesisCommonConfig").getMethod("getAtmosphereExitHeight").invoke(null)).doubleValue();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return 0.0;
        }
    }

    public static boolean enabled() {
        return !FORCED_OFF && !broken && CamafyConfig.genesisEntryMatchesTheView();
    }

    /** How far over a body of edge {@code size} something comes in; 0 with the option off. */
    public static double over(double size) {
        if (!enabled()) return 0.0;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        int chunks = server == null ? 8 : Math.max(2, server.getPlayerList().getViewDistance());
        double half = size / 2.0;
        double wanted = half * (BodyLanding.entryHeight() / 16.0 + BELOW_GAP) / (chunks * 16.0);
        if (planetIsTheGround()) {
            double exit = exitHeight();
            if (exit > SEA + 1.0) wanted = (half + EXIT_GAP) * Math.max(0.0, BodyLanding.entryHeight() - SEA) / (exit - SEA);
        }
        return Math.min(wanted, SHARE_OF_THE_WAY_OUT * (half + EXIT_GAP));
    }

    /** Whether a ship Genesis has found not yet touching {@code body} is inside the window (Genesis' own boxes, by reflection). */
    public static boolean within(Object ship, Object shipAabb, Object body, long ticks, Object registry) {
        if (!enabled()) return false;
        try {
            if (distanceTo == null) {
                Class<?> obb = Class.forName("shipwrights.genesis.math.OBB");
                obbOf = body.getClass().getMethod("getOBB", long.class, Registry.class);
                actualSize = body.getClass().getMethod("getActualSize");
                fromShip = obb.getMethod("fromShip", org.joml.primitives.AABBic.class, org.joml.Matrix4dc.class);
                shipToWorld = ship.getClass().getMethod("getShipToWorld");
                shipToWorld.trySetAccessible();
                distanceTo = obb.getMethod("distanceTo", obb);
            }
            Object bodyBox = obbOf.invoke(body, ticks, registry);
            Object shipBox = fromShip.invoke(null, shipAabb, shipToWorld.invoke(ship));
            return (double) distanceTo.invoke(bodyBox, shipBox) <= over(((Number) actualSize.invoke(body)).doubleValue());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            Camafy.LOGGER.warn("[Camafy] VS Genesis' bodies can't be measured; ships come in when they touch one: {}", e.toString());
            return false;
        }
    }
}
