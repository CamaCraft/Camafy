package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.world.ClosedDimensions;
import net.camacraft.camafy.world.DimensionRedirects;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.List;

/**
 * What falls into a planet from space lands on it ({@code genesis.entitiesLandOnBodies}): VS Genesis lands ships that
 * touch a body, and what rides them, but anything else (a player flying or falling on their own, a mob, an item) went
 * through the planet's cube and on to its centre. With bodies pulling in space (Gravity Unbound), things fall into them.
 *
 * <p>Four times a second, in Genesis' space: a loaded entity (with what rides it) that isn't on or beside a ship (Genesis
 * lands those with the ship) and is within half a body's size of its centre, plus the window a ship comes in at
 * ({@link GenesisEntryWindow}), comes
 * into that body's world as Genesis brings a landing ship in: at Genesis' atmosphere entry height (its common config,
 * 1440 by default), at a place near the world's origin (within 128 blocks of 0, 0), with its own velocity turned so the
 * body's centre is down and scaled as Genesis scales a ship's coming down (by 2). The owner (2026-10-24): "It should
 * teleport me in the sky just like ships do". It then falls the whole way: an elytra, water or a parachute saves a player.
 * Only bodies that are worlds here and not {@link ClosedDimensions closed}; never a star (its heat deals with what falls
 * in). Its departure record is cleared. Since 0.1.50.</p>
 */
public final class BodyLanding {
    private static final int PERIOD = 5;

    private BodyLanding() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((TickEvent.LevelTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.level instanceof ServerLevel level && level.getGameTime() % PERIOD == 0
                    && net.camacraft.camafy.tick.TickRates.of(level).runsNormally()) tick(level); // not while frozen (/tick)
        });
    }

    private static void tick(ServerLevel space) {
        if (!CamafyConfig.genesisEntitiesLandOnBodies() || !Celestials.isSpace(space)) return;
        List<Celestials.Body> bodies = new ArrayList<>();
        for (Celestials.Body b : Celestials.bodies(space)) {
            if (b.kind() != Celestials.Kind.BODY) continue;
            ServerLevel world = space.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, b.id()));
            if (world != null && !ClosedDimensions.isClosed(world)) bodies.add(b);
        }
        if (bodies.isEmpty()) return;
        List<Entity> landing = new ArrayList<>();
        List<Celestials.Body> onto = new ArrayList<>();
        for (Entity e : space.getAllEntities()) {
            if (e == null || !e.isAlive() || e.isPassenger() || e.isSpectator()) continue;
            for (Celestials.Body b : bodies) {
                double r = b.radius() + GenesisEntryWindow.over(b.radius() * 2.0);
                if (e.position().distanceToSqr(b.position()) > r * r) continue;
                // on or beside a ship: Genesis lands it with the ship
                if (Ships.anyIntersecting(space, e.getBoundingBox().inflate(2))) break;
                landing.add(e);
                onto.add(b);
                break;
            }
        }
        for (int i = 0; i < landing.size(); i++) land(space, landing.get(i), onto.get(i));
    }

    private static void land(ServerLevel space, Entity entity, Celestials.Body body) {
        ServerLevel world = space.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, body.id()));
        if (world == null) return;
        int x = space.random.nextInt(257) - 128, z = space.random.nextInt(257) - 128;
        int ground = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int y = Math.max(ground + 2, entryHeight());
        // its velocity as Genesis turns a landing ship's: the way from the body's centre to it becomes up, then doubled
        Vec3 v = entity.getDeltaMovement();
        Vec3 out = entity.position().subtract(body.position());
        Vec3 arrival = Vec3.ZERO;
        if (out.lengthSqr() > 1e-9 && v.lengthSqr() > 1e-12) {
            Quaterniond turn = new Quaterniond().rotateTo(new Vector3d(out.x, out.y, out.z).normalize(), new Vector3d(0, 1, 0));
            Vector3d t = turn.transform(new Vector3d(v.x, v.y, v.z)).mul(GenesisTravelMotion.TO_PLANET);
            arrival = new Vec3(t.x, t.y, t.z);
        }
        Celestials.noteEntityArrival(entity);
        for (Entity p : entity.getIndirectPassengers()) Celestials.noteEntityArrival(p);
        Camafy.LOGGER.info("[Camafy] {} fell into {} from space: comes in at {} {} {} moving {} (genesis.entitiesLandOnBodies)",
                entity.getName().getString(), body.id(), x, y, z, arrival);
        DimensionRedirects.send(entity, world, new Vec3(x + 0.5, y, z + 0.5), arrival);
    }

    /** Genesis' atmosphere entry height (where it brings a landing ship in), read from its config; 1440 if it can't be. */
    static int entryHeight() {
        try {
            return (int) Class.forName("shipwrights.genesis.config.GenesisCommonConfig").getMethod("getAtmosphereEntryHeight").invoke(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            return 1440;
        }
    }
}
