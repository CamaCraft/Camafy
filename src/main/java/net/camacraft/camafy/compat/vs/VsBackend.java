package net.camacraft.camafy.compat.vs;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * <b>Internal, not API.</b> The seam between Camafy's ship facade and Valkyrien Skies,
 * implemented only by the class Camafy loads by name when VS is present. It has no fallbacks
 * and no failure guards; {@link Ships}, {@link ShipRef}, {@link ShipEntities}, {@link ShipForces}
 * and {@link ShipCollisions} add both. Public only because the implementation lives in a
 * subpackage.
 */
public interface VsBackend {
    /** {@link #transform} operations. POS moves a point; DIR only rotates; VEC rotates and scales. */
    int POS_TO_WORLD = 0;
    int POS_TO_SHIP = 1;
    int DIR_TO_WORLD = 2;
    int DIR_TO_SHIP = 3;
    int VEC_TO_WORLD = 4;
    int VEC_TO_SHIP = 5;

    // ---- world queries -------------------------------------------------------------------

    @Nullable
    ShipRef managing(Level level, int chunkX, int chunkZ, boolean includeUnloaded);

    boolean chunkInShipyard(Level level, int chunkX, int chunkZ);

    @Nullable
    ShipRef byId(Level level, long id, boolean includeUnloaded);

    void intersecting(Level level, AABB worldBox, boolean includeUnloaded, Consumer<ShipRef> out);

    boolean anyIntersecting(Level level, AABB worldBox, boolean includeUnloaded);

    void forEachLoaded(Level level, Consumer<ShipRef> out);

    void forEachLoadedId(Level level, LongConsumer out);

    void forEachShipBoxNear(Level level, AABB worldBox, Consumer<AABB> out);

    void forEachShipPointNear(Level level, double x, double y, double z, double radius, Ships.PointConsumer out);

    BlockHitResult clip(Level level, ClipContext context, long skipShipId);

    <T> T inShipFrame(Player player, BlockPos pos, Supplier<T> what);

    OptionalDouble blockMassKg(BlockState state);

    @Nullable
    Vec3 dimensionGravity(Level level);

    /** Gravity on a ship with none of its own in this dimension, m/s², world axes. */
    Vec3 shipGravity(Level level);

    /**
     * Server start, before the levels exist: gives VS's dimensions Ad Astra's gravity (see
     * {@code impl.AdAstraShipGravity}). Returns the line to log, or null.
     */
    @Nullable
    String syncAdAstraGravity(MinecraftServer server);

    /** After a datapack reload: puts the synced entries back. Returns a line to log, or null. */
    @Nullable
    String resyncAdAstraGravity();

    /** Server stopped: forgets the synced entries. */
    void clearAdAstraGravity();

    // ---- one ship --------------------------------------------------------------------------

    boolean exists(ShipRef ship);

    boolean isLoaded(ShipRef ship);

    boolean isClientShip(ShipRef ship);

    /** Applies {@code op} to {@code inOut}; false (untouched) when the ship can't be resolved. */
    boolean transform(ShipRef ship, ShipRef.Pose pose, int op, Vector3d inOut);

    boolean matrix(ShipRef ship, ShipRef.Pose pose, boolean shipToWorld, Matrix4d out);

    boolean rotation(ShipRef ship, ShipRef.Pose pose, Quaterniond out);

    /** Uniform ship-to-world scale, NaN when unresolved. */
    double scale(ShipRef ship, ShipRef.Pose pose);

    /** Centre of mass in world space. */
    boolean position(ShipRef ship, ShipRef.Pose pose, Vector3d out);

    /** Linear (m/s) and angular (rad/s) velocity, world axes. */
    boolean motion(ShipRef ship, Vector3d velocity, Vector3d omega);

    /** Kilograms on the server, NaN on the client or when unresolved. */
    double mass(ShipRef ship);

    /** The ship's slug (its name as VS keeps it), or null when unresolved or it has none. */
    @Nullable
    String slug(ShipRef ship);

    /** Renames a server ship (its slug); false when unresolved or a client ship. */
    boolean setSlug(ShipRef ship, String slug);

    /** VS's static flag on the server; false on the client or when unresolved. */
    boolean isStatic(ShipRef ship);

    /** Sets VS's static flag on a server ship; false when the ship can't be resolved. @since 0.1.82 */
    boolean setStatic(ShipRef ship, boolean value);

    /** Scales a server ship in place (VS's own scaling, position and motion kept); false when it can't be. @since 0.1.83 */
    boolean setScale(ShipRef ship, double scale);

    /** Moves a server ship to a pose with a velocity, a spin and a scale in one step (VS's own teleport). @since 0.1.83 */
    boolean teleport(ShipRef ship, org.joml.Vector3dc pos, org.joml.Quaterniondc rot, org.joml.Vector3dc vel, org.joml.Vector3dc omega, double scale);

    /** Gravity acting on this ship, m/s², world axes; null when unresolved. */
    @Nullable
    Vec3 gravity(ShipRef ship);

    @Nullable
    AABB worldBounds(ShipRef ship);

    /** Inclusive block bounds in ship space, null when the ship has no blocks or is unresolved. */
    @Nullable
    BoundingBox shipyardBlocks(ShipRef ship);

    /** Calls {@code out} (if given) per active chunk; returns the count, or -1 when unresolved. */
    int forEachActiveChunk(ShipRef ship, @Nullable ShipRef.ChunkConsumer out);

    /** VS's own ship-yaw (radians) to world-yaw (degrees) conversion; NaN when unresolved. */
    double yawToWorld(ShipRef ship, double shipYawRadians);

    // ---- entities --------------------------------------------------------------------------

    @Nullable
    Vec3 carryPerTick(Entity entity);

    double addedYaw(Entity entity);

    boolean changedShipLastTick(Entity entity);

    boolean isCarried(Entity entity);

    int ticksSinceShip(Entity entity);

    /** Ship space; null when its client said nothing (no player, not carried). */
    @Nullable
    Vec3 reportedOnShip(Entity entity);

    /** {@link ShipRef#NO_ID} when none. */
    long lastShipId(Entity entity);

    boolean keepRiding(Entity entity, long shipId);

    boolean stepOff(Entity entity, long shipId);

    void setReportedOnShip(Entity entity, @Nullable Vec3 place);

    void releaseRiding(Entity entity);

    boolean letGo(Entity entity, long ifShipId, boolean keepMomentum);

    @Nullable
    ShipRef mountedTo(Entity entity);

    /**
     * Whether VS's entity renderer hook draws this entity with a ship's render transform: seated
     * on a ship, living in a shipyard, or riding something that lives in one. Client thread.
     */
    boolean drawnWithShipTransform(Entity entity, float partialTick);

    /**
     * How VS's entity renderer hook draws this entity, or null when it doesn't turn it: see
     * {@link ShipEntities#drawnPose}. Client thread.
     */
    @org.jetbrains.annotations.Nullable
    ShipEntities.DrawnPose drawnPose(Entity entity, float partialTick);

    boolean isDraggable(Entity entity);

    boolean collidingWithUnloadedShips(Entity entity);

    @Nullable
    ShipLerp lerp(Entity entity);

    boolean setLerpSteps(Entity entity, int steps);

    boolean stepShipLerp(Entity entity);

    // ---- forces ----------------------------------------------------------------------------

    /** Registers the shared attachment and attaches it to ships as they load. */
    boolean setupForces();

    boolean forcesReady();

    boolean queueImpulse(ServerLevel level, long shipId, Vec3 impulse, @Nullable Vec3 point, boolean pointInShip);

    boolean queueAngularImpulse(ServerLevel level, long shipId, Vec3 angularImpulse);

    boolean queueSpinDamping(ServerLevel level, long shipId, double fraction);

    /** All the ship's motion taken out at the first physics step it moves in (0.1.63; false where unsupported). */
    default boolean queueStop(ServerLevel level, long shipId) {
        return false;
    }

    boolean setContinuous(ServerLevel level, long shipId, ResourceLocation key, List<PointForce> forces, int ttlTicks);

    void clearContinuous(ServerLevel level, long shipId, ResourceLocation key);

    void clearContinuousEverywhere(ResourceLocation key);

    void registerHook(ResourceLocation key, PhysicsHook hook);

    void unregisterHook(ResourceLocation key);

    // ---- collisions ------------------------------------------------------------------------

    /** Starts listening to VS's collision events (later calls do nothing). Throws if VS refuses. */
    void listenForCollisions();

    /**
     * The physics-thread filter: contacts meeting slower than this (m/s) are dropped unless they
     * start a collision. NaN when nobody subscribes: the listeners then return at once.
     */
    void setCollisionFilter(double minApproachMps);

    /** The first exception the listeners caught on the physics thread, or null. */
    @Nullable
    Throwable collisionFailure();

    /**
     * Everything physics reported since the last call, resolved to ships, oriented and merged
     * per pair, grouped by level (all unmodifiable). Server thread.
     */
    Map<ServerLevel, List<ShipCollision>> drainCollisions(MinecraftServer server, double minApproachMps);

    /**
     * Drops whatever is queued; {@code newSession} also forgets the learned normal convention and
     * the {@link #collisionEventsSeen} count.
     */
    void clearCollisions(boolean newSession);

    /**
     * How many collision events VS has fired at Camafy's listeners this session, counted before
     * any filtering (0 while not listening). Any at all means VS reports collisions natively.
     */
    long collisionEventsSeen();

    /**
     * The physics backend VS's pipeline runs on the server ({@code KRUNCH_CLASSIC},
     * {@code KRUNCH_PHYSX}, {@code KRUNCH_JOLT}), else the configured one, else null when neither
     * can be read. Read reflectively: VS doesn't expose it in its api.
     */
    @Nullable
    String physicsBackend(MinecraftServer server);

    /**
     * One server tick of the collision fallback for backends without collision events: watches
     * every loaded ship's motion and probes the hulls of those that suddenly slowed. Same record
     * shape as {@link #drainCollisions}. Server thread, once per tick.
     */
    Map<ServerLevel, List<ShipCollision>> fallbackCollisions(MinecraftServer server, double minApproachMps);

    /** Forgets everything the fallback remembers about ships (a new server, or none). */
    void clearFallback();

    /** The fallback's counters since the last call, for debug logging (resets them). */
    String fallbackStats();

    // ---- joints ----------------------------------------------------------------------------

    /**
     * Hands VS a fixed joint holding {@code ship} to {@code other} (a ship id or
     * {@link ShipJoints#GROUND}) as they are now, at a world point. Fills {@code anchorsOut} with
     * the two anchors (ship space; world space on the ground). Null when a ship isn't loaded.
     */
    @Nullable
    JointHandle glue(ServerLevel level, long ship, long other, Vec3 worldPoint, ShipJoints.Settings settings, Vec3[] anchorsOut);

    /** Removes a joint from VS, or cancels it while pending. */
    void removeJoint(JointHandle handle);

    /** The live joints with {@code ship} at either end. */
    List<ShipJoint> jointsOf(ServerLevel level, long ship);

    /**
     * The ships Valkyrien Skies' joints connect to {@code ship}, directly or through other ships (Clockwork's
     * bearings, VMod's constraints, Camafy's own joints...): the rest of its connected group, without {@code ship}
     * itself and without the ground. Empty with no joints.
     */
    default long[] connectedShips(ServerLevel level, long ship) {
        return new long[0];
    }

    /** Common setup: Camafy's corrections to how VS sees some blocks (moving pistons), registered with VS's API. */
    default void registerBlockStateFixes() {
    }

    /** Server tick end: activations, tears, drops. */
    void tickJoints(MinecraftServer server);

    /** Server tick: scaled ships' hull boxes for their drag, and VS's collision events heard for the contact governor. */
    void tickShipSafety(MinecraftServer server);

    /** Server stopped: forgets every joint (VS's physics world is gone with them). */
    void clearJoints();

    /**
     * The live side of a {@link ShipJoint}: state and measurements, written by the backend (the
     * measurements on the physics thread) and read by the facade without locking.
     */
    interface JointHandle {
        /** Called once, right after the facade wrapped the handle. */
        void bind(ShipJoint joint);

        ShipJoint.State state();

        int vsId();

        double stretch();

        double twist();

        double separatingSpeed();

        double load();

        double peakLoad();

        String endReason();

        /** How the load is known: "compliance", "native" or "probe". */
        String loadMode();
    }
}
