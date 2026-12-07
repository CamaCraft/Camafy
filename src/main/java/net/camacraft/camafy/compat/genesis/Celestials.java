package net.camacraft.camafy.compat.genesis;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VS Genesis 0.7's celestial bodies for every CamaCraft mod: where each body is, how big, how strong its gravity, which
 * kind it is and what it orbits, the body a world belongs to, whether a world is space, and Camafy's settings for each
 * body ({@link CelestialSettings}: gravity strength and reach, a star's heat, a planet's look). Read by reflection, so
 * nothing here needs Genesis to be installed; without Genesis 0.7 every list is empty and every body null.
 *
 * <p><b>Coordinates.</b> In Genesis' space ({@code genesis:great_unknown}) a body's position is the block position of
 * its centre in that world, and a body of {@code size} is a cube of that edge: its surface is {@code size / 2} from the
 * centre along an axis. Things in space are drawn at {@link #spaceScale} (1/16) of their size on a planet.</p>
 *
 * <p><b>Departures.</b> When Genesis moves a ship (and what rides it) from a planet into space, the ship's id and the
 * entities' UUIDs are recorded with the planet and the game time ({@link #departure}); a gravity provider holds that
 * planet's pull off until the traveller is clear of it. Recorded by {@code mixin.genesis.GenesisTravelMixin}.</p>
 *
 * @since 0.1.50
 */
public final class Celestials {
    /** A body's kind, from Genesis' type ({@code genesis:star}, {@code genesis:body}, {@code genesis:blackhole}). */
    public enum Kind { STAR, BODY, BLACK_HOLE, OTHER }

    /**
     * A body as it stands at one moment.
     *
     * @param position its centre, in space blocks
     * @param size     the edge of its cube, space blocks
     * @param gravity  Genesis' own gravity value: surface gravity in Earth gravities (Earth 1.0, the moon 0.1622)
     * @param parent   what it orbits, or null (a star or a body fixed in place)
     */
    public record Body(ResourceLocation id, Kind kind, Vec3 position, double size, double gravity, @Nullable ResourceLocation parent,
                       CelestialSettings.Entry settings) {
        /** Half the cube's edge: the distance from the centre to the middle of a face. */
        public double radius() {
            return size / 2.0;
        }
    }

    /** Where a traveller left a planet for space: the planet's body and the game time (of the space world) it left at. */
    public record Departure(ResourceLocation body, long gameTime) {
    }

    public static final ResourceLocation SPACE = new ResourceLocation("genesis", "great_unknown");
    public static final ResourceLocation SUBSPACE = new ResourceLocation("genesis", "subspace");
    private static final ResourceKey<Registry<Object>> CELESTIALS = ResourceKey.createRegistryKey(new ResourceLocation("genesis", "celestials"));
    private static final boolean AVAILABLE = ModPresence.version("genesis").startsWith("1.20.1-0.7.");

    private static final Map<Long, Departure> SHIP_DEPARTURES = new ConcurrentHashMap<>();
    private static final Map<UUID, Departure> ENTITY_DEPARTURES = new ConcurrentHashMap<>();
    private static final Map<Level, Snapshot> SNAPSHOTS = Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** The bodies at one game tick, Genesis time and registry size (Genesis' clock stands still while the daylight cycle is off). */
    private record Snapshot(long gameTime, long ticks, int count, int settings, List<Body> bodies) {
    }

    private static volatile boolean resolved;
    private static volatile boolean broken;
    private static MethodHandle getTicks, getPosition, getActualSize, gravity, type, typeId, transformProvider;
    private static java.lang.reflect.Field parentId;

    private Celestials() {
    }

    /** VS Genesis 0.7 is there to ask. */
    public static boolean available() {
        return AVAILABLE && !broken;
    }

    /** Genesis' space or its subspace: the worlds where bodies stand as bodies (and things are at {@link #spaceScale}). */
    public static boolean isSpace(Level level) {
        ResourceLocation id = level.dimension().location();
        return AVAILABLE && (id.equals(SPACE) || id.equals(SUBSPACE));
    }

    /** Genesis' scale for things in {@code level}: 1/16 in space and subspace, 1 elsewhere. */
    public static double spaceScale(Level level) {
        return isSpace(level) ? 0.0625 : 1.0;
    }

    /** The body a world is (its id is the world's id), or null when it isn't one. */
    public static @Nullable ResourceLocation bodyOf(Level level) {
        if (!available()) return null;
        Registry<Object> registry = registry(level);
        ResourceLocation id = level.dimension().location();
        return registry != null && registry.containsKey(id) ? id : null;
    }

    /** {@code bodyOf(level)}'s own gravity (Earth gravities), or NaN when the world isn't a body. */
    public static double surfaceGravity(Level level) {
        ResourceLocation id = bodyOf(level);
        if (id == null) return Double.NaN;
        Body body = body(level, id);
        return body == null ? Double.NaN : body.gravity() * body.settings().gravityScale();
    }

    /**
     * Every body at this level's Genesis time, worked out once per game tick and level (positions at the tick, no
     * partial tick). Empty without Genesis.
     */
    public static List<Body> bodies(Level level) {
        if (!available() || !resolve()) return List.of();
        long ticks;
        try {
            ticks = (long) getTicks.invokeExact(level);
        } catch (Throwable t) {
            fail(t);
            return List.of();
        }
        Registry<Object> registry = registry(level);
        int count = registry == null ? 0 : registry.size();
        Snapshot snap = SNAPSHOTS.get(level);
        int settings = CelestialSettings.revision();
        if (snap != null && snap.ticks == ticks && snap.gameTime == level.getGameTime() && snap.count == count && snap.settings == settings) {
            return snap.bodies;
        }
        List<Body> out = compute(level, ticks, 0F);
        SNAPSHOTS.put(level, new Snapshot(level.getGameTime(), ticks, count, settings, out));
        return out;
    }

    /** Every body at {@code ticks + partialTick} (a client drawing between ticks). Not cached. */
    public static List<Body> bodies(Level level, long ticks, float partialTick) {
        if (!available() || !resolve()) return List.of();
        return compute(level, ticks, partialTick);
    }

    /** One body by id at this level's Genesis time, or null. */
    public static @Nullable Body body(Level level, ResourceLocation id) {
        for (Body body : bodies(level)) {
            if (body.id().equals(id)) return body;
        }
        return null;
    }

    /** Genesis' clock for {@code level} ({@code GenesisMod.getTicks}), or the game time without Genesis. */
    public static long ticks(Level level) {
        if (!available() || !resolve()) return level.getGameTime();
        try {
            return (long) getTicks.invokeExact(level);
        } catch (Throwable t) {
            fail(t);
            return level.getGameTime();
        }
    }

    // ---- departures ---------------------------------------------------------------------------------------------

    /** Where the ship {@code shipId} last left a planet for space, or null. */
    public static @Nullable Departure departure(long shipId) {
        return SHIP_DEPARTURES.get(shipId);
    }

    /** Where {@code entity} last left a planet for space, or null. */
    public static @Nullable Departure departure(Entity entity) {
        return ENTITY_DEPARTURES.get(entity.getUUID());
    }

    /** Notes that a ship left {@code body} for space at {@code gameTime} (Genesis' teleporter, through the mixin). */
    public static void noteShipDeparture(long shipId, ResourceLocation body, long gameTime) {
        SHIP_DEPARTURES.put(shipId, new Departure(body, gameTime));
    }

    public static void noteEntityDeparture(Entity entity, ResourceLocation body, long gameTime) {
        ENTITY_DEPARTURES.put(entity.getUUID(), new Departure(body, gameTime));
    }

    /** A traveller came down onto a planet: its last departure no longer stands. */
    public static void noteShipArrival(long shipId) {
        SHIP_DEPARTURES.remove(shipId);
    }

    public static void noteEntityArrival(Entity entity) {
        ENTITY_DEPARTURES.remove(entity.getUUID());
    }

    /** One call of Genesis' travel teleporter: which way, from which world into which, at what time. */
    private record Travel(boolean toSpace, ResourceLocation from, long gameTime) {
    }

    private static final ThreadLocal<Travel> TRAVEL = new ThreadLocal<>();

    /** Genesis starts moving a ship (and what rides it) between a planet and space (mixin.genesis.GenesisTravelMixin). */
    public static void travelStarts(String direction, Level from, Level to) {
        TRAVEL.set(new Travel("PLANET_TO_SPACE".equals(direction), from.dimension().location(), to.getGameTime()));
        GenesisTravelMotion.travelStarts(from, to);
    }

    public static void travelEnds() {
        TRAVEL.remove();
        GenesisTravelMotion.travelEnds();
        GenesisRiders.travelEnds();
    }

    /** True while Genesis moves things out to space, false while it moves them down to a planet, null otherwise. */
    static @Nullable Boolean travellingToSpace() {
        Travel t = TRAVEL.get();
        return t == null ? null : t.toSpace();
    }

    /** One ship of the current travel (mixin.genesis.GenesisShipTravelMixin). */
    public static void shipTravels(long shipId) {
        shipTravels(shipId, null);
    }

    /** As {@link #shipTravels(long)}, with Genesis' {@code TeleportData} for the ship (where it goes), for {@link GenesisRiders}. */
    public static void shipTravels(long shipId, @Nullable Object teleportData) {
        Travel t = TRAVEL.get();
        if (t == null) return;
        if (t.toSpace()) noteShipDeparture(shipId, t.from(), t.gameTime());
        else noteShipArrival(shipId);
        GenesisRiders.shipTravels(shipId, teleportData);
    }

    /** One entity of the current travel, passengers too (mixin.genesis.GenesisEntityTravelMixin). */
    public static void entityTravels(Entity entity) {
        Travel t = TRAVEL.get();
        if (t == null) return;
        if (t.toSpace()) noteEntityDeparture(entity, t.from(), t.gameTime());
        else noteEntityArrival(entity);
    }

    /** Settings loaded with the world, synced to every client; departures forgotten when the server stops. */
    public static void init(net.minecraftforge.eventbus.api.IEventBus forge) {
        GenesisRiders.init(forge);
        forge.addListener((net.minecraftforge.event.server.ServerStartingEvent e) -> CelestialSettings.load(e.getServer()));
        forge.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> {
            CelestialSettings.unload();
            clear();
        });
        forge.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                GenesisRuntimePlanets.NET.toPlayer(player, new GenesisRuntimePlanets.Settings(CelestialSettings.toJson().toString()));
            }
        });
    }

    /** Changes a body's settings, saves them and tells every client. */
    public static void changeSettings(ResourceLocation body, CelestialSettings.Entry entry) {
        CelestialSettings.set(body, entry);
        GenesisRuntimePlanets.NET.toAll(new GenesisRuntimePlanets.Settings(CelestialSettings.toJson().toString()));
    }

    /** Forgets everything recorded (the server stopped). */
    public static void clear() {
        SHIP_DEPARTURES.clear();
        ENTITY_DEPARTURES.clear();
        SNAPSHOTS.clear();
    }

    // ---- reading Genesis ----------------------------------------------------------------------------------------

    static @Nullable Registry<Object> registry(Level level) {
        return level.registryAccess().registry(CELESTIALS).orElse(null);
    }

    private static List<Body> compute(Level level, long ticks, float partialTick) {
        Registry<Object> registry = registry(level);
        if (registry == null) return List.of();
        List<Body> out = new ArrayList<>();
        try {
            for (Object c : registry) {
                ResourceLocation id = registry.getKey(c);
                if (id == null) continue;
                Vector3dc p = (Vector3dc) getPosition.invoke(c, ticks, partialTick, (Registry<?>) registry);
                double size = (double) getActualSize.invoke(c);
                double g = (double) gravity.invoke(c);
                Object t = type.invoke(c);
                ResourceLocation typeName = (ResourceLocation) typeId.invoke(t);
                Kind kind = switch (typeName.toString()) {
                    case "genesis:star" -> Kind.STAR;
                    case "genesis:body" -> Kind.BODY;
                    case "genesis:blackhole" -> Kind.BLACK_HOLE;
                    default -> Kind.OTHER;
                };
                ResourceLocation parent = null;
                Object provider = transformProvider.invoke(c);
                if (parentId != null && parentId.getDeclaringClass().isInstance(provider)) parent = (ResourceLocation) parentId.get(provider);
                out.add(new Body(id, kind, new Vec3(p.x(), p.y(), p.z()), size, g, parent, CelestialSettings.of(id)));
            }
        } catch (Throwable t) {
            fail(t);
            return List.of();
        }
        return List.copyOf(out);
    }

    private static boolean resolve() {
        if (resolved) return !broken;
        synchronized (Celestials.class) {
            if (resolved) return !broken;
            try {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> genesis = Class.forName("shipwrights.genesis.GenesisMod");
                Class<?> body = Class.forName("shipwrights.genesis.space.Celestial");
                Class<?> celestialType = Class.forName("shipwrights.genesis.space.type.CelestialType");
                Class<?> provider = Class.forName("shipwrights.genesis.space.transformProvider.CelestialTransformProvider");
                getTicks = lookup.findStatic(genesis, "getTicks", MethodType.methodType(long.class, Level.class));
                getPosition = lookup.findVirtual(body, "getPosition", MethodType.methodType(Vector3dc.class, long.class, float.class, Registry.class))
                        .asType(MethodType.methodType(Vector3dc.class, Object.class, long.class, float.class, Registry.class));
                getActualSize = lookup.findVirtual(body, "getActualSize", MethodType.methodType(double.class))
                        .asType(MethodType.methodType(double.class, Object.class));
                gravity = lookup.findVirtual(body, "gravity", MethodType.methodType(double.class)).asType(MethodType.methodType(double.class, Object.class));
                type = lookup.findVirtual(body, "type", MethodType.methodType(celestialType)).asType(MethodType.methodType(Object.class, Object.class));
                typeId = lookup.findVirtual(celestialType, "getID", MethodType.methodType(ResourceLocation.class))
                        .asType(MethodType.methodType(ResourceLocation.class, Object.class));
                transformProvider = lookup.findVirtual(body, "transformProvider", MethodType.methodType(provider))
                        .asType(MethodType.methodType(Object.class, Object.class));
                try {
                    parentId = Class.forName("shipwrights.genesis.space.transformProvider.OrbitingTransformProvider").getDeclaredField("parentID");
                    parentId.setAccessible(true);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    parentId = null;
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                fail(e);
            }
            resolved = true;
        }
        return !broken;
    }

    private static void fail(Throwable t) {
        if (!broken) Camafy.LOGGER.warn("[Camafy] VS Genesis' bodies can't be read; celestial features stand down: {}", t.toString());
        broken = true;
    }
}
