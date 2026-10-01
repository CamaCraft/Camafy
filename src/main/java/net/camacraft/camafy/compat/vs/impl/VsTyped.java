package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.compat.vs.ShipRef;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4dc;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.valkyrienskies.core.api.ships.PhysShip;
import org.joml.primitives.AABBd;
import org.valkyrienskies.core.api.ships.ClientShip;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.LoadedShip;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.world.ServerShipWorld;
import org.valkyrienskies.core.api.world.ShipWorld;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.common.VSGameUtilsKt;
import org.valkyrienskies.mod.common.config.DimensionParametersResolver;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;
import org.valkyrienskies.mod.common.util.IEntityDraggingInformationProvider;
import org.valkyrienskies.mod.util.McMathUtilKt;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The typed tier: Camafy's ship helpers taking and returning raw Valkyrien Skies types, for
 * mods that <b>hard-depend on VS</b> and have per-tick paths where a {@link ShipRef} lookup per
 * call is too much (Gravity Unbound). Everything else should use the facade in the parent
 * package, which is safe without VS and fails soft. The facade is implemented on top of these
 * methods, so both tiers always agree.
 *
 * <p>Only the VS core <em>api</em> types and VS's public helpers are used, never core
 * internals. Nothing here is guarded: exceptions propagate. Scope, units and spaces are as
 * described in the parent package: loaded ships in the level's own dimension unless a method
 * says otherwise; velocities in m/s; directions rotate without scaling unless named
 * "vector".
 */
public final class VsTyped {
    private VsTyped() {}

    // ---- worlds and lookups ------------------------------------------------------------------

    /**
     * The ship world for a level: the server's for a {@link ServerLevel}, the client's for the
     * client level, null for anything else (fake/preview levels). Unlike VS's own
     * {@code getShipWorld(Level)} it never touches client classes on a dedicated server.
     */
    @Nullable
    public static ShipWorld shipWorld(@Nullable Level level) {
        if (level instanceof ServerLevel server) return ValkyrienSkies.api().getServerShipWorld(server.getServer());
        if (level != null && level.isClientSide() && FMLEnvironment.dist.isClient()) {
            return ValkyrienSkies.api().getShipWorld(level);
        }
        return null;
    }

    /** VS's id string for the level's dimension (cached by VS on the level). */
    public static String dimensionId(Level level) {
        return VSGameUtilsKt.getDimensionId(level);
    }

    /**
     * VS's id string for a dimension that may have no level yet: its registry and id, as VS
     * builds it for a level ({@code "minecraft:dimension:ad_astra:moon"}).
     *
     * @since 0.1.8
     */
    public static String dimensionId(ResourceKey<Level> dimension) {
        return dimension.registry() + ":" + dimension.location();
    }

    /** Whether the ship lives in this level's dimension. */
    public static boolean inDimension(Ship ship, Level level) {
        return dimensionId(level).equals(ship.getChunkClaimDimension());
    }

    /** The loaded ship with this id in the level's dimension, or null. */
    @Nullable
    public static LoadedShip loaded(Level level, long id) {
        ShipWorld world = shipWorld(level);
        if (world == null) return null;
        LoadedShip ship = world.getLoadedShips().getById(id);
        return ship != null && inDimension(ship, level) ? ship : null;
    }

    /** The ship with this id in the level's dimension, loaded or not (loaded object preferred). */
    @Nullable
    public static Ship any(Level level, long id) {
        ShipWorld world = shipWorld(level);
        if (world == null) return null;
        Ship ship = world.getLoadedShips().getById(id);
        if (ship == null) ship = world.getAllShips().getById(id);
        return ship != null && inDimension(ship, level) ? ship : null;
    }

    /**
     * The loaded server ship with this id in the level's dimension, or null. Only loaded ships
     * may carry attachments: VS throws when asked for an unloaded ship's attachment.
     */
    @Nullable
    public static LoadedServerShip loadedServer(ServerLevel level, long id) {
        ServerShipWorld world = ValkyrienSkies.api().getServerShipWorld(level.getServer());
        if (world == null) return null;
        LoadedServerShip ship = world.getLoadedShips().getById(id);
        return ship != null && inDimension(ship, level) ? ship : null;
    }

    /** Whether the chunk belongs to VS's shipyard in this level's dimension. */
    public static boolean chunkInShipyard(Level level, int chunkX, int chunkZ) {
        ShipWorld world = shipWorld(level);
        return world != null && world.isChunkInShipyard(chunkX, chunkZ, dimensionId(level));
    }

    /**
     * The ship whose shipyard holds this chunk, or null. {@code includeUnloaded} false returns
     * only a loaded ship (the usual case).
     */
    @Nullable
    public static Ship managingChunk(Level level, int chunkX, int chunkZ, boolean includeUnloaded) {
        ShipWorld world = shipWorld(level);
        if (world == null) return null;
        String dimension = dimensionId(level);
        if (!world.isChunkInShipyard(chunkX, chunkZ, dimension)) return null;
        Ship ship = world.getAllShips().getByChunkPos(chunkX, chunkZ, dimension);
        if (ship == null || includeUnloaded) return ship;
        return world.getLoadedShips().getById(ship.getId());
    }

    /** The loaded ship managing a block position or point, or null. */
    @Nullable
    public static Ship managing(Level level, double x, double y, double z) {
        return managingChunk(level, floor(x) >> 4, floor(z) >> 4, false);
    }

    /** Loaded ships in the level's dimension whose world bounds intersect the box. */
    public static void forEachIntersecting(Level level, AABB box, Consumer<? super LoadedShip> out) {
        ShipWorld world = shipWorld(level);
        if (world == null) return;
        for (LoadedShip ship : world.getLoadedShips().getIntersecting(joml(box), dimensionId(level))) {
            out.accept(ship);
        }
    }

    public static List<LoadedShip> intersecting(Level level, AABB box) {
        List<LoadedShip> out = new ArrayList<>(2);
        forEachIntersecting(level, box, out::add);
        return out;
    }

    /** Every loaded ship in the level's dimension. */
    public static void forEachLoaded(Level level, Consumer<? super LoadedShip> out) {
        ShipWorld world = shipWorld(level);
        if (world == null) return;
        String dimension = dimensionId(level);
        for (LoadedShip ship : world.getLoadedShips()) {
            if (dimension.equals(ship.getChunkClaimDimension())) out.accept(ship);
        }
    }

    // ---- ShipRef bridge ----------------------------------------------------------------------

    /** The live ship behind a ref, or null (unloaded, deleted, level gone). */
    @Nullable
    public static Ship resolve(ShipRef ref) {
        Level level = ref.level();
        if (level == null) return null;
        ShipWorld world = shipWorld(level);
        if (world == null) return null;
        Ship ship = world.getLoadedShips().getById(ref.id());
        if (ship == null && ref.includesUnloaded()) ship = world.getAllShips().getById(ref.id());
        return ship != null && inDimension(ship, level) ? ship : null;
    }

    /** A facade ref for a ship (loaded-scope). */
    public static ShipRef ref(Level level, Ship ship) {
        return ShipRef.of(level, ship.getId());
    }

    // ---- transforms --------------------------------------------------------------------------

    /** The transform for a pose; {@link ShipRef.Pose#RENDER} is the tick transform on a server ship. */
    public static ShipTransform transform(Ship ship, ShipRef.Pose pose) {
        return switch (pose) {
            case TICK -> ship.getTransform();
            case PREV_TICK -> ship.getPrevTickTransform();
            case RENDER -> ship instanceof ClientShip client ? client.getRenderTransform() : ship.getTransform();
        };
    }

    /** Ship-space point to world, in place. */
    public static Vector3d toWorld(ShipTransform t, Vector3d inOut) {
        return t.getShipToWorld().transformPosition(inOut);
    }

    /** World point to ship space, in place. */
    public static Vector3d toShip(ShipTransform t, Vector3d inOut) {
        return t.getWorldToShip().transformPosition(inOut);
    }

    /** Ship direction to world, rotation only, in place. */
    public static Vector3d dirToWorld(ShipTransform t, Vector3d inOut) {
        return t.getShipToWorldRotation().transform(inOut);
    }

    /** World direction to ship axes, rotation only, in place. */
    public static Vector3d dirToShip(ShipTransform t, Vector3d inOut) {
        return t.getShipToWorldRotation().transformInverse(inOut);
    }

    public static Vec3 toWorld(Ship ship, Vec3 shipPos) {
        return vec(toWorld(ship.getTransform(), jvec(shipPos)));
    }

    public static Vec3 toShip(Ship ship, Vec3 worldPos) {
        return vec(toShip(ship.getTransform(), jvec(worldPos)));
    }

    public static Vec3 dirToWorld(Ship ship, Vec3 shipDir) {
        return vec(dirToWorld(ship.getTransform(), jvec(shipDir)));
    }

    public static Vec3 dirToShip(Ship ship, Vec3 worldDir) {
        return vec(dirToShip(ship.getTransform(), jvec(worldDir)));
    }

    /** Ship-to-world rotation of a pose (a copy). */
    public static Quaterniond rotation(Ship ship, ShipRef.Pose pose) {
        return new Quaterniond(transform(ship, pose).getShipToWorldRotation());
    }

    /** Uniform ship-to-world scale of a transform: 1 for ordinary ships. */
    public static double scale(ShipTransform t) {
        Vector3dc s = t.getShipToWorldScaling();
        double scale = Math.cbrt(Math.abs(s.x() * s.y() * s.z()));
        return Double.isFinite(scale) && scale > 1.0e-6 ? scale : 1.0;
    }

    public static double scale(Ship ship) {
        return scale(ship.getTransform());
    }

    /** Axis-aligned bounds of a box's eight corners through {@code m} (conservative when rotated). */
    public static AABB transformBox(Matrix4dc m, AABB box) {
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        Vector3d c = new Vector3d();
        for (int i = 0; i < 8; i++) {
            m.transformPosition((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY,
                    (i & 4) == 0 ? box.minZ : box.maxZ, c);
            minX = Math.min(minX, c.x);
            minY = Math.min(minY, c.y);
            minZ = Math.min(minZ, c.z);
            maxX = Math.max(maxX, c.x);
            maxY = Math.max(maxY, c.y);
            maxZ = Math.max(maxZ, c.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public static AABB worldBoxToShip(Ship ship, AABB worldBox) {
        return transformBox(ship.getTransform().getWorldToShip(), worldBox);
    }

    public static AABB shipBoxToWorld(Ship ship, AABB shipBox) {
        return transformBox(ship.getTransform().getShipToWorld(), shipBox);
    }

    /** Where a world point from last tick is now, had it been glued to the ship. */
    public static Vec3 prevTickToCurrent(Ship ship, Vec3 prevWorldPos) {
        Vector3d v = toShip(ship.getPrevTickTransform(), jvec(prevWorldPos));
        return vec(toWorld(ship.getTransform(), v));
    }

    /** Where a world point glued to the ship was last tick. */
    public static Vec3 currentToPrevTick(Ship ship, Vec3 worldPos) {
        Vector3d v = toShip(ship.getTransform(), jvec(worldPos));
        return vec(toWorld(ship.getPrevTickTransform(), v));
    }

    // ---- motion ------------------------------------------------------------------------------

    /**
     * Velocity of the ship's material at a world point, m/s: v + ω × (p − centre of mass).
     * (VS's deprecated {@code getOmega()} is the same ω; this uses {@code getAngularVelocity()}.)
     */
    public static Vector3d velocityAt(Ship ship, double x, double y, double z, Vector3d dest) {
        Vector3dc v = ship.getVelocity();
        Vector3dc w = ship.getAngularVelocity();
        Vector3dc c = ship.getTransform().getPositionInWorld();
        double rx = x - c.x(), ry = y - c.y(), rz = z - c.z();
        return dest.set(v.x() + (w.y() * rz - w.z() * ry), v.y() + (w.z() * rx - w.x() * rz),
                v.z() + (w.x() * ry - w.y() * rx));
    }

    public static Vec3 velocityAt(Ship ship, Vec3 worldPos) {
        return vec(velocityAt(ship, worldPos.x, worldPos.y, worldPos.z, new Vector3d()));
    }

    /** Ship mass in kg on the server; NaN for a client ship (VS doesn't sync it). */
    public static double mass(Ship ship) {
        return ship instanceof ServerShip server ? server.getInertiaData().getMass() : Double.NaN;
    }

    /**
     * The gravity VS applies to ships in this level's dimension, m/s², world axes: VS's
     * per-dimension parameters (datapacks, and since 0.1.8 Camafy's entries for Ad Astra's
     * dimensions: see {@link AdAstraShipGravity}), else its default (0, -10, 0). A fresh vector.
     * Doesn't know VS Genesis's space; {@link ShipGravities#dimension} does.
     */
    public static Vector3d dimensionGravity(Level level) {
        DimensionParametersResolver.Parameters parameters =
                DimensionParametersResolver.INSTANCE.getDimensionMap().get(dimensionId(level));
        Vector3dc gravity = parameters != null ? parameters.getGravity() : null;
        return new Vector3d(gravity != null ? gravity : McMathUtilKt.getDEFAULT_WORLD_GRAVITY());
    }

    /**
     * Whether VS's parameter table lists the level's dimension. Always false on a dedicated
     * server's clients: VS fills the table from server datapacks.
     *
     * @since 0.1.8
     */
    public static boolean hasParameters(Level level) {
        return DimensionParametersResolver.INSTANCE.getDimensionMap().containsKey(dimensionId(level));
    }

    // ---- entities ----------------------------------------------------------------------------

    /** VS's drag state for an entity, or null for an entity VS doesn't track. */
    @Nullable
    public static EntityDraggingInformation dragInfo(Entity entity) {
        return entity instanceof IEntityDraggingInformationProvider provider ? provider.getDraggingInformation() : null;
    }

    // ---- physics hooks -----------------------------------------------------------------------

    /**
     * Runs {@code hook} on the physics thread for every loaded server ship, every physics step,
     * through Camafy's single force attachment (the same one the facade's
     * {@code ShipForces} uses), replacing any hook under the same key.
     */
    public static void registerPhysicsHook(ResourceLocation key, TypedPhysicsHook hook) {
        ForceHooks.register(key, hook);
    }

    public static void unregisterPhysicsHook(ResourceLocation key) {
        ForceHooks.unregister(key);
    }

    // ---- conversions -------------------------------------------------------------------------

    public static AABBd joml(AABB box) {
        return new AABBd(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    public static Vector3d jvec(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    public static Vec3 vec(Vector3dc v) {
        return new Vec3(v.x(), v.y(), v.z());
    }

    static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
