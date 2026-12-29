package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.compat.vs.PhysicsHook;
import net.camacraft.camafy.compat.vs.PointForce;
import net.camacraft.camafy.compat.vs.ShipCollision;
import net.camacraft.camafy.compat.vs.ShipJoint;
import net.camacraft.camafy.compat.vs.ShipJoints;
import net.camacraft.camafy.compat.vs.ShipLerp;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.compat.vs.VsBackend;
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
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.ClientShip;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.LoadedShip;
import org.valkyrienskies.core.api.ships.QueryableShipData;
import org.valkyrienskies.core.api.ships.ServerShip;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.api.ships.properties.IShipActiveChunksSet;
import org.valkyrienskies.core.api.ships.properties.ShipTransform;
import org.valkyrienskies.core.api.world.ServerShipWorld;
import org.valkyrienskies.core.api.world.ShipWorld;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.common.BlockStateInfo;
import org.valkyrienskies.mod.common.PlayerUtil;
import org.valkyrienskies.mod.common.VSGameUtilsKt;
import org.valkyrienskies.mod.common.util.EntityDragger;
import org.valkyrienskies.mod.common.util.EntityDraggingInformation;
import org.valkyrienskies.mod.common.util.EntityLerper;
import org.valkyrienskies.mod.common.util.EntityShipCollisionUtils;
import org.valkyrienskies.mod.common.world.RaycastUtilsKt;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * The facade's backend, loaded by name only when VS is present. Thin: the ship logic lives in
 * {@link VsTyped} (shared with the typed tier), forces in {@link CamafyForceQueue}, collision
 * events in {@link CollisionBridge}, the collision fallback for backends without events in
 * {@link CollisionFallback}, and which backend VS runs in {@link PhysicsBackendProbe}.
 */
public final class VsBackendImpl implements VsBackend {
    public VsBackendImpl() {}

    // ---- world queries -------------------------------------------------------------------

    @Override
    @Nullable
    public ShipRef managing(Level level, int chunkX, int chunkZ, boolean includeUnloaded) {
        Ship ship = VsTyped.managingChunk(level, chunkX, chunkZ, includeUnloaded);
        return ship == null ? null : ref(level, ship.getId(), includeUnloaded);
    }

    @Override
    public boolean chunkInShipyard(Level level, int chunkX, int chunkZ) {
        return VsTyped.chunkInShipyard(level, chunkX, chunkZ);
    }

    @Override
    @Nullable
    public ShipRef byId(Level level, long id, boolean includeUnloaded) {
        Ship ship = includeUnloaded ? VsTyped.any(level, id) : VsTyped.loaded(level, id);
        return ship == null ? null : ref(level, id, includeUnloaded);
    }

    @Override
    public void intersecting(Level level, AABB worldBox, boolean includeUnloaded, Consumer<ShipRef> out) {
        if (!includeUnloaded) {
            VsTyped.forEachIntersecting(level, worldBox, ship -> out.accept(ShipRef.of(level, ship.getId())));
            return;
        }
        ShipWorld world = VsTyped.shipWorld(level);
        if (world == null) return;
        for (Ship ship : world.getAllShips().getIntersecting(VsTyped.joml(worldBox), VsTyped.dimensionId(level))) {
            out.accept(ShipRef.ofAny(level, ship.getId()));
        }
    }

    @Override
    public boolean anyIntersecting(Level level, AABB worldBox, boolean includeUnloaded) {
        ShipWorld world = VsTyped.shipWorld(level);
        if (world == null) return false;
        QueryableShipData<? extends Ship> ships = includeUnloaded ? world.getAllShips() : world.getLoadedShips();
        if (ships.isEmpty()) return false;
        return ships.getIntersecting(VsTyped.joml(worldBox), VsTyped.dimensionId(level)).iterator().hasNext();
    }

    @Override
    public void forEachLoaded(Level level, Consumer<ShipRef> out) {
        VsTyped.forEachLoaded(level, ship -> out.accept(ShipRef.of(level, ship.getId())));
    }

    @Override
    public void forEachLoadedId(Level level, LongConsumer out) {
        VsTyped.forEachLoaded(level, ship -> out.accept(ship.getId()));
    }

    @Override
    public void forEachShipBoxNear(Level level, AABB worldBox, Consumer<AABB> out) {
        VsTyped.forEachIntersecting(level, worldBox, ship -> out.accept(VsTyped.worldBoxToShip(ship, worldBox)));
    }

    @Override
    public void forEachShipPointNear(Level level, double x, double y, double z, double radius, Ships.PointConsumer out) {
        AABB around = new AABB(x - radius, y - radius, z - radius, x + radius, y + radius, z + radius);
        Vector3d local = new Vector3d();
        VsTyped.forEachIntersecting(level, around, ship -> {
            ship.getTransform().getWorldToShip().transformPosition(x, y, z, local);
            out.accept(local.x, local.y, local.z);
        });
    }

    @Override
    public <T> T inShipFrame(Player player, BlockPos pos, Supplier<T> what) {
        PlayerUtil.transformPlayerTemporarily(player, player.level(), pos);
        try {
            return what.get();
        } finally {
            PlayerUtil.untransformPlayer(player);
        }
    }

    @Override
    public BlockHitResult clip(Level level, ClipContext context, long skipShipId) {
        // true: a ship hit's location comes back in world space (its block pos and face stay in ship space)
        return skipShipId == ShipRef.NO_ID
                ? RaycastUtilsKt.clipIncludeShips(level, context, true)
                : RaycastUtilsKt.clipIncludeShips(level, context, true, skipShipId, false);
    }

    @Override
    public OptionalDouble blockMassKg(BlockState state) {
        if (!BlockStateInfo.isSortedRegistryInitialized()) return OptionalDouble.empty();
        Object mass;
        try {
            kotlin.Pair<?, ?> info = BlockStateInfo.INSTANCE.get(state);
            mass = info == null ? null : info.getFirst();
        } catch (NoSuchElementException noProviderAnswered) {
            return OptionalDouble.empty();
        }
        return mass instanceof Double kg && Double.isFinite(kg) ? OptionalDouble.of(kg) : OptionalDouble.empty();
    }

    @Override
    @Nullable
    public Vec3 dimensionGravity(Level level) {
        return VsTyped.vec(ShipGravities.dimension(level));
    }

    @Override
    public Vec3 shipGravity(Level level) {
        return VsTyped.vec(ShipGravities.ambient(level));
    }

    @Override
    @Nullable
    public String syncAdAstraGravity(MinecraftServer server) {
        return AdAstraShipGravity.apply(server);
    }

    @Override
    @Nullable
    public String resyncAdAstraGravity() {
        return AdAstraShipGravity.reapply();
    }

    @Override
    public void clearAdAstraGravity() {
        AdAstraShipGravity.clear();
    }

    // ---- one ship --------------------------------------------------------------------------

    @Override
    public boolean exists(ShipRef ship) {
        return VsTyped.resolve(ship) != null;
    }

    @Override
    public boolean isLoaded(ShipRef ship) {
        return VsTyped.resolve(ship) instanceof LoadedShip;
    }

    @Override
    public boolean isClientShip(ShipRef ship) {
        return VsTyped.resolve(ship) instanceof ClientShip;
    }

    @Override
    public boolean transform(ShipRef ref, ShipRef.Pose pose, int op, Vector3d inOut) {
        Ship ship = VsTyped.resolve(ref);
        if (ship == null) return false;
        ShipTransform t = VsTyped.transform(ship, pose);
        switch (op) {
            case POS_TO_WORLD -> VsTyped.toWorld(t, inOut);
            case POS_TO_SHIP -> VsTyped.toShip(t, inOut);
            case DIR_TO_WORLD -> VsTyped.dirToWorld(t, inOut);
            case DIR_TO_SHIP -> VsTyped.dirToShip(t, inOut);
            case VEC_TO_WORLD -> t.getShipToWorld().transformDirection(inOut);
            case VEC_TO_SHIP -> t.getWorldToShip().transformDirection(inOut);
            default -> throw new IllegalArgumentException("unknown transform op " + op);
        }
        return true;
    }

    @Override
    public boolean matrix(ShipRef ref, ShipRef.Pose pose, boolean shipToWorld, Matrix4d out) {
        Ship ship = VsTyped.resolve(ref);
        if (ship == null) return false;
        ShipTransform t = VsTyped.transform(ship, pose);
        Matrix4dc m = shipToWorld ? t.getShipToWorld() : t.getWorldToShip();
        out.set(m);
        return true;
    }

    @Override
    public boolean rotation(ShipRef ref, ShipRef.Pose pose, Quaterniond out) {
        Ship ship = VsTyped.resolve(ref);
        if (ship == null) return false;
        out.set(VsTyped.transform(ship, pose).getShipToWorldRotation());
        return true;
    }

    @Override
    public double scale(ShipRef ref, ShipRef.Pose pose) {
        Ship ship = VsTyped.resolve(ref);
        return ship == null ? Double.NaN : VsTyped.scale(VsTyped.transform(ship, pose));
    }

    @Override
    public boolean position(ShipRef ref, ShipRef.Pose pose, Vector3d out) {
        Ship ship = VsTyped.resolve(ref);
        if (ship == null) return false;
        out.set(VsTyped.transform(ship, pose).getPositionInWorld());
        return true;
    }

    @Override
    public boolean motion(ShipRef ref, Vector3d velocity, Vector3d omega) {
        Ship ship = VsTyped.resolve(ref);
        if (ship == null) return false;
        velocity.set(ship.getVelocity());
        omega.set(ship.getAngularVelocity());
        return true;
    }

    @Override
    public double mass(ShipRef ref) {
        Ship ship = VsTyped.resolve(ref);
        return ship == null ? Double.NaN : VsTyped.mass(ship);
    }

    @Override
    public String slug(ShipRef ref) {
        Ship ship = VsTyped.resolve(ref);
        return ship == null ? null : ship.getSlug();
    }

    @Override
    public boolean setSlug(ShipRef ref, String slug) {
        if (!(VsTyped.resolve(ref) instanceof ServerShip ship)) return false;
        ship.setSlug(slug);
        return true;
    }

    @Override
    public boolean isStatic(ShipRef ref) {
        return VsTyped.resolve(ref) instanceof ServerShip ship && ship.isStatic();
    }

    @Override
    public boolean setScale(ShipRef ref, double scale) {
        if (!(VsTyped.resolve(ref) instanceof ServerShip ship) || !(scale > 0.0) || !Double.isFinite(scale)) return false;
        ShipTransform t = ship.getTransform();
        org.joml.Vector3dc vel = ship instanceof LoadedServerShip loaded ? loaded.getVelocity() : new org.joml.Vector3d();
        org.joml.Vector3dc omega = ship instanceof LoadedServerShip loaded ? loaded.getOmega() : new org.joml.Vector3d();
        return VsTeleport.teleport(ref.level().getServer(), ship, t.getPositionInWorld(), t.getShipToWorldRotation(), vel, omega, scale);
    }

    @Override
    public boolean teleport(ShipRef ref, org.joml.Vector3dc pos, org.joml.Quaterniondc rot, org.joml.Vector3dc vel, org.joml.Vector3dc omega, double scale) {
        if (!(VsTyped.resolve(ref) instanceof ServerShip ship) || !(scale > 0.0) || !Double.isFinite(scale)) return false;
        return VsTeleport.teleport(ref.level().getServer(), ship, pos, rot, vel, omega, scale);
    }

    @Override
    public boolean setStatic(ShipRef ref, boolean value) {
        if (!(VsTyped.resolve(ref) instanceof ServerShip ship)) return false;
        ship.setStatic(value);
        return true;
    }

    @Override
    @Nullable
    public Vec3 gravity(ShipRef ref) {
        Ship ship = VsTyped.resolve(ref);
        return ship == null ? null : VsTyped.vec(ShipGravities.actingOn(ref.level(), ship));
    }

    @Override
    @Nullable
    public AABB worldBounds(ShipRef ref) {
        Ship ship = VsTyped.resolve(ref);
        AABBdc b = ship == null ? null : ship.getWorldAABB();
        return b == null ? null : new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    @Override
    @Nullable
    public BoundingBox shipyardBlocks(ShipRef ref) {
        Ship ship = VsTyped.resolve(ref);
        AABBic b = ship == null ? null : ship.getShipAABB();
        if (b == null) return null;
        // VS's maximum is exclusive (it adds 1 to the last block); normalise to inclusive
        int minX = Math.min(b.minX(), b.maxX()), maxX = Math.max(b.minX(), b.maxX()) - 1;
        int minY = Math.min(b.minY(), b.maxY()), maxY = Math.max(b.minY(), b.maxY()) - 1;
        int minZ = Math.min(b.minZ(), b.maxZ()), maxZ = Math.max(b.minZ(), b.maxZ()) - 1;
        if (maxX < minX || maxY < minY || maxZ < minZ) return null; // no blocks
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    @Override
    public int forEachActiveChunk(ShipRef ref, @Nullable ShipRef.ChunkConsumer out) {
        Ship ship = VsTyped.resolve(ref);
        IShipActiveChunksSet chunks = ship == null ? null : ship.getActiveChunksSet();
        if (chunks == null) return -1;
        if (out != null) chunks.forEach(out::accept);
        return chunks.getSize();
    }

    @Override
    public double yawToWorld(ShipRef ref, double shipYawRadians) {
        Ship ship = VsTyped.resolve(ref);
        return ship == null ? Double.NaN : EntityLerper.INSTANCE.yawToWorld(ship, shipYawRadians);
    }

    // ---- entities --------------------------------------------------------------------------

    @Override
    @Nullable
    public Vec3 carryPerTick(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        Vector3dc added = info == null ? null : info.getAddedMovementLastTick();
        return added == null || !added.isFinite() ? null : VsTyped.vec(added);
    }

    @Override
    public double addedYaw(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        return info == null ? 0.0 : info.getAddedYawRotLastTick();
    }

    @Override
    public boolean changedShipLastTick(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        return info != null && info.getChangedShipLastTick();
    }

    @Override
    public boolean isCarried(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        return info != null && info.isEntityBeingDraggedByAShip();
    }

    @Override
    public int ticksSinceShip(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        return info == null || info.getLastShipStoodOn() == null ? Integer.MAX_VALUE : info.getTicksSinceStoodOnShip();
    }

    @Override
    @Nullable
    public Vec3 reportedOnShip(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        Vector3dc at = info == null || !info.isEntityBeingDraggedByAShip() ? null : info.getServerRelativePlayerPosition();
        return at == null || !at.isFinite() ? null : VsTyped.vec(at);
    }

    @Override
    public void setReportedOnShip(Entity entity, @Nullable Vec3 place) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return;
        info.setServerRelativePlayerPosition(place == null ? null : new org.joml.Vector3d(place.x, place.y, place.z));
        info.setServerRelativePlayerYaw(null);
    }

    @Override
    public long lastShipId(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        Long id = info == null ? null : info.getLastShipStoodOn();
        return id == null ? ShipRef.NO_ID : id;
    }

    @Override
    public boolean keepRiding(Entity entity, long shipId) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return false;
        Long current = info.getLastShipStoodOn();
        // only on a change: the setter arms a boarding impulse and flags a ship change
        if (current == null || current != shipId) info.setLastShipStoodOn(shipId);
        // (this setter also disarms that boarding impulse)
        info.setTicksSinceStoodOnShip(0);
        // VS's own escape hatch for its collision-mismatch wipe of the standing state
        info.setIgnoreNextGroundStand(true);
        return true;
    }

    @Override
    public boolean stepOff(Entity entity, long shipId) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return false;
        Long current = info.getLastShipStoodOn();
        if (current == null || current != shipId) info.setLastShipStoodOn(shipId);
        info.setTicksSinceStoodOnShip(0); // (disarms the boarding impulse as well)
        info.setAddedMovementLastTick(new org.joml.Vector3d()); // from before the ride
        // VS notes only at the end of its drag pass whether a body is mounted, and would leave it out of this tick's
        info.setMountedToEntity(false);
        return true;
    }

    @Override
    public void releaseRiding(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info != null) info.setIgnoreNextGroundStand(false);
    }

    @Override
    public boolean letGo(Entity entity, long ifShipId, boolean keepMomentum) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return false;
        Long current = info.getLastShipStoodOn();
        if (current == null) return false;
        if (ifShipId != ShipRef.NO_ID && current != ifShipId) return false;
        // No ship: VS's next drag pass skips the carry and pushes the entity by the motion the
        // ship gave it last tick instead (its hand-off), then forgets that motion - unless that
        // motion is dropped here. The counter at the window's end keeps a stale id from reviving
        // the carry.
        if (keepMomentum) ShipCarryVs.startSpin(entity, info);
        else info.setAddedMovementLastTick(new org.joml.Vector3d());
        info.setLastShipStoodOn(null);
        info.setTicksSinceStoodOnShip(EntityDraggingInformation.TICKS_TO_DRAG_ENTITIES);
        info.setIgnoreNextGroundStand(false);
        return true;
    }

    @Override
    @Nullable
    public ShipRef mountedTo(Entity entity) {
        LoadedShip ship = VSGameUtilsKt.getShipMountedTo(entity);
        return ship == null ? null : ShipRef.of(entity.level(), ship.getId());
    }

    /**
     * Exactly the three cases VS 2.4.11's {@code MixinEntityRenderDispatcher.render} (feature
     * shipyard_entities) handles before {@code EntityRenderer.render}: an entity seated on a ship
     * ({@code getShipMountedToData}, the seat's pose and the ship's rotation), an entity inside a
     * shipyard (its handler's {@code applyRenderTransform}), and the passenger of a vehicle inside
     * one ({@code applyRenderOnMountedEntity}, the ship's rotation).
     */
    @Override
    public boolean drawnWithShipTransform(Entity entity, float partialTick) {
        if (VSGameUtilsKt.getShipMountedToData(entity, partialTick) != null) return true;
        Level level = entity.level();
        if (VSGameUtilsKt.getLoadedShipManagingPos(level, entity.blockPosition()) != null) return true;
        Entity vehicle = entity.getVehicle();
        return vehicle != null && VSGameUtilsKt.getLoadedShipManagingPos(level, vehicle.blockPosition()) != null;
    }

    @Override
    @Nullable
    public net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose drawnPose(Entity entity, float partialTick) {
        // the three cases of VS's MixinEntityRenderDispatcher.render (feature/shipyard_entities), in its order
        org.valkyrienskies.mod.common.entity.ShipMountedToData mounted = VSGameUtilsKt.getShipMountedToData(entity, partialTick);
        if (mounted != null && mounted.getShipMountedTo() instanceof ClientShip ship) {
            ShipTransform t = ship.getRenderTransform();
            Vector3d at = t.getShipToWorld().transformPosition(mounted.getMountPosInShip(), new Vector3d());
            return drawnPose(t, new Vec3(at.x, at.y, at.z), true);
        }
        Level level = entity.level();
        if (VSGameUtilsKt.getLoadedShipManagingPos(level, entity.blockPosition()) instanceof ClientShip ship) {
            ShipTransform t = ship.getRenderTransform();
            Vec3 pos = entity.getPosition(partialTick);
            Vector3d at = t.getShipToWorld().transformPosition(new Vector3d(pos.x, pos.y, pos.z));
            return drawnPose(t, new Vec3(at.x, at.y, at.z), true);
        }
        Entity vehicle = entity.getVehicle();
        if (vehicle != null && VSGameUtilsKt.getLoadedShipManagingPos(level, vehicle.blockPosition()) instanceof ClientShip ship) {
            // only turned (AbstractShipyardEntityHandler.applyRenderOnMountedEntity), where vanilla put it
            ShipTransform t = ship.getRenderTransform();
            org.joml.Quaternionf rotation = new org.joml.Quaternionf(t.getShipToWorldRotation());
            return new net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose(entity.getPosition(partialTick), rotation,
                    new org.joml.Vector3f(1.0F, 1.0F, 1.0F), false);
        }
        return null;
    }

    private static net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose drawnPose(ShipTransform t, Vec3 origin, boolean moved) {
        Vector3dc scale = t.getShipToWorldScaling();
        return new net.camacraft.camafy.compat.vs.ShipEntities.DrawnPose(origin, new org.joml.Quaternionf(t.getShipToWorldRotation()),
                new org.joml.Vector3f((float) scale.x(), (float) scale.y(), (float) scale.z()), moved);
    }

    @Override
    public boolean isDraggable(Entity entity) {
        return EntityDragger.isDraggable(entity);
    }

    @Override
    public boolean collidingWithUnloadedShips(Entity entity) {
        return EntityShipCollisionUtils.isCollidingWithUnloadedShips(entity);
    }

    @Override
    @Nullable
    public ShipLerp lerp(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return null;
        Long id = info.getLastShipStoodOn();
        Vector3dc target = info.getLerpPositionOnShip();
        Double yaw = info.getLerpYawOnShip();
        Vector3dc before = info.getRelativePositionOnShip();
        return new ShipLerp(id == null ? ShipRef.NO_ID : id, target == null ? null : VsTyped.vec(target),
                yaw == null ? Double.NaN : yaw, info.getLerpSteps(), before == null ? null : VsTyped.vec(before),
                info.isEntityBeingDraggedByAShip());
    }

    @Override
    public boolean setLerpSteps(Entity entity, int steps) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null) return false;
        info.setLerpSteps(steps);
        return true;
    }

    @Override
    public boolean stepShipLerp(Entity entity) {
        EntityDraggingInformation info = VsTyped.dragInfo(entity);
        if (info == null || info.getLerpSteps() <= 0) return false;
        Long id = info.getLastShipStoodOn();
        Ship ship = id == null ? null : VsTyped.any(entity.level(), id);
        if (ship == null) return false;
        EntityLerper.INSTANCE.lerpStep(info, ship, entity);
        return true;
    }

    // ---- forces ----------------------------------------------------------------------------

    @Override
    public boolean setupForces() {
        return ForceAttachments.setup();
    }

    @Override
    public boolean forcesReady() {
        return ForceAttachments.ready();
    }

    @Override
    public boolean queueImpulse(ServerLevel level, long shipId, Vec3 impulse, @Nullable Vec3 point, boolean pointInShip) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.of(ship);
        if (queue == null) return false;
        double px = 0.0, py = 0.0, pz = 0.0;
        if (point != null) {
            Vector3d p = new Vector3d(point.x, point.y, point.z);
            if (!pointInShip) ship.getTransform().getWorldToShip().transformPosition(p);
            px = p.x;
            py = p.y;
            pz = p.z;
        }
        return queue.offer(new CamafyForceQueue.OneShot(CamafyForceQueue.OneShot.IMPULSE, impulse.x, impulse.y, impulse.z,
                point != null, px, py, pz, CamafyForceQueue.gameTick()));
    }

    @Override
    public boolean queueAngularImpulse(ServerLevel level, long shipId, Vec3 angularImpulse) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.of(ship);
        return queue != null && queue.offer(new CamafyForceQueue.OneShot(CamafyForceQueue.OneShot.ANGULAR_IMPULSE,
                angularImpulse.x, angularImpulse.y, angularImpulse.z, false, 0.0, 0.0, 0.0, CamafyForceQueue.gameTick()));
    }

    @Override
    public boolean queueStop(ServerLevel level, long shipId) {
        if (!ScaledShipPhysics.VS_BUILD_MATCHES) return false; // measured on VS 2.4.11 only
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.of(ship);
        return queue != null && queue.offer(new CamafyForceQueue.OneShot(CamafyForceQueue.OneShot.STOP,
                2.0, 0.0, 0.0, false, 0.0, 0.0, 0.0, CamafyForceQueue.gameTick()));
    }

    @Override
    public boolean queueSpinDamping(ServerLevel level, long shipId, double fraction) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.of(ship);
        return queue != null && queue.offer(new CamafyForceQueue.OneShot(CamafyForceQueue.OneShot.DAMP_SPIN,
                fraction, 0.0, 0.0, false, 0.0, 0.0, 0.0, CamafyForceQueue.gameTick()));
    }

    @Override
    public boolean setContinuous(ServerLevel level, long shipId, ResourceLocation key, List<PointForce> forces, int ttlTicks) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.of(ship);
        if (queue == null) return false;
        Matrix4dc worldToShip = ship.getTransform().getWorldToShip();
        double[] data = new double[forces.size() * CamafyForceQueue.STRIDE];
        Vector3d p = new Vector3d();
        int n = 0;
        for (PointForce force : forces) {
            Vec3 f = force.force();
            Vec3 at = force.worldPoint();
            if (!finite(f) || (at != null && !finite(at))) continue;
            data[n] = f.x;
            data[n + 1] = f.y;
            data[n + 2] = f.z;
            if (at != null) {
                worldToShip.transformPosition(at.x, at.y, at.z, p);
                data[n + 3] = p.x;
                data[n + 4] = p.y;
                data[n + 5] = p.z;
                data[n + 6] = 1.0;
            }
            n += CamafyForceQueue.STRIDE;
        }
        if (n == 0) {
            queue.remove(key);
            return true;
        }
        long expiresAt = ttlTicks <= 0 ? Long.MAX_VALUE : CamafyForceQueue.gameTick() + ttlTicks;
        queue.put(key, n == data.length ? data : java.util.Arrays.copyOf(data, n), expiresAt);
        return true;
    }

    @Override
    public void clearContinuous(ServerLevel level, long shipId, ResourceLocation key) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        CamafyForceQueue queue = ship == null ? null : ForceAttachments.existing(ship);
        if (queue != null) queue.remove(key);
    }

    @Override
    public void clearContinuousEverywhere(ResourceLocation key) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerShipWorld world = server == null ? null : ValkyrienSkies.api().getServerShipWorld(server);
        if (world == null) return;
        for (LoadedServerShip ship : world.getLoadedShips()) {
            CamafyForceQueue queue = ForceAttachments.existing(ship);
            if (queue != null) queue.remove(key);
        }
    }

    @Override
    public void registerHook(ResourceLocation key, PhysicsHook hook) {
        ForceHooks.register(key, hook);
    }

    @Override
    public void unregisterHook(ResourceLocation key) {
        ForceHooks.unregister(key);
    }

    // ---- collisions ------------------------------------------------------------------------

    @Override
    public void tickShipSafety(MinecraftServer server) {
        if (server.getTickCount() % 100 == 0) ContactGovernor.ensureListening();
        ContactProximity.serverTick(server);
        ScaledShipPhysics.serverTick(server);
    }

    @Override
    public void listenForCollisions() {
        CollisionBridge.listen();
    }

    @Override
    public void setCollisionFilter(double minApproachMps) {
        CollisionBridge.filter(minApproachMps);
    }

    @Override
    @Nullable
    public Throwable collisionFailure() {
        return CollisionBridge.failure();
    }

    @Override
    public Map<ServerLevel, List<ShipCollision>> drainCollisions(MinecraftServer server, double minApproachMps) {
        return CollisionBridge.drain(server, minApproachMps);
    }

    @Override
    public void clearCollisions(boolean newSession) {
        CollisionBridge.clear(newSession);
    }

    @Override
    public long collisionEventsSeen() {
        return CollisionBridge.eventsSeen();
    }

    @Override
    @Nullable
    public String physicsBackend(MinecraftServer server) {
        return PhysicsBackendProbe.name(server);
    }

    @Override
    public Map<ServerLevel, List<ShipCollision>> fallbackCollisions(MinecraftServer server, double minApproachMps) {
        return CollisionFallback.tick(server, minApproachMps);
    }

    @Override
    public void clearFallback() {
        CollisionFallback.clear();
    }

    @Override
    public String fallbackStats() {
        return CollisionFallback.stats();
    }

    // ---- joints ----------------------------------------------------------------------------

    @Override
    @Nullable
    public JointHandle glue(ServerLevel level, long ship, long other, Vec3 worldPoint, ShipJoints.Settings settings,
                            Vec3[] anchorsOut) {
        return ShipJointRegistry.glue(level, ship, other, worldPoint, settings, anchorsOut);
    }

    @Override
    public void removeJoint(JointHandle handle) {
        ShipJointRegistry.remove(handle);
    }

    @Override
    public List<ShipJoint> jointsOf(ServerLevel level, long ship) {
        return ShipJointRegistry.jointsOf(level, ship);
    }

    @Override
    public long[] connectedShips(ServerLevel level, long ship) {
        // VS's per-dimension adapter keeps every joint made through it (Clockwork's bearings, VMod's
        // constraints, Camafy's ShipJoints) by ship, and walks the joint graph itself
        org.valkyrienskies.mod.common.util.GameToPhysicsAdapter adapter =
                org.valkyrienskies.mod.common.ValkyrienSkiesMod.getOrCreateGTPA(VsTyped.dimensionId(level));
        java.util.Set<Integer> direct = adapter.getJointsFromShip(ship);
        if (direct == null || direct.isEmpty()) return NO_IDS;
        java.util.List<Long> group = adapter.getAllConnectedShips(ship);
        if (group == null || group.isEmpty()) return NO_IDS;
        long[] out = new long[group.size()];
        int n = 0;
        for (Long id : group) {
            if (id != null && id != ship) out[n++] = id;
        }
        return n == 0 ? NO_IDS : java.util.Arrays.copyOf(out, n);
    }

    private static final long[] NO_IDS = new long[0];

    @Override
    public void registerBlockStateFixes() {
        MovingPistonPhysics.register();
        WeightlessBlocks.register();
    }

    @Override
    public void tickJoints(MinecraftServer server) {
        ShipJointRegistry.tick(server);
    }

    @Override
    public void clearJoints() {
        ShipJointRegistry.clear();
    }

    // ---- internals -----------------------------------------------------------------------------

    private static ShipRef ref(Level level, long id, boolean includeUnloaded) {
        return includeUnloaded ? ShipRef.ofAny(level, id) : ShipRef.of(level, id);
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
