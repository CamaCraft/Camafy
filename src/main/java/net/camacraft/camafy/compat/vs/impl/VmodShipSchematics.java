package net.camacraft.camafy.compat.vs.impl;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import kotlin.Unit;
import net.camacraft.camafy.Camafy;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.camacraft.camafy.compat.vs.ShipSchematics;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.spaceeye.valkyrien_ship_schematics.ShipSchematic;
import net.spaceeye.valkyrien_ship_schematics.containers.v1.ChunkyBlockData;
import net.spaceeye.valkyrien_ship_schematics.containers.v1.EntityItem;
import net.spaceeye.valkyrien_ship_schematics.interfaces.IShipSchematic;
import net.spaceeye.valkyrien_ship_schematics.interfaces.IShipSchematicInfo;
import net.spaceeye.valkyrien_ship_schematics.interfaces.v1.IShipInfo;
import net.spaceeye.valkyrien_ship_schematics.interfaces.v1.IShipSchematicDataV1;
import net.spaceeye.vmod.compat.schem.SchemCompatObj;
import net.spaceeye.vmod.schematic.SchematicActionsQueue;
import net.spaceeye.vmod.schematic.VModShipSchematicV2;
import net.spaceeye.vmod.schematic.VModShipSchematicV2Kt;
import net.spaceeye.vmod.utils.GetQuatFromDirKt;
import org.jetbrains.annotations.Nullable;
import org.joml.AxisAngle4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.primitives.AABBic;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.mod.common.assembly.ShipAssembler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * {@link ShipSchematics} on VMod 1.9 (its toolgun's Schem mode, called directly): a copy holds the ship
 * and every ship VMod finds joined to it, their blocks and block entities, the entities on and in them, and what VS's
 * schematic events let addons attach (Clockwork, Trackwork). Containers are always copied and pasted with their
 * contents whatever VMod's own server settings say: a caller removes what it copied ({@link #remove}), so nothing is
 * duplicated.
 * Pastes go where the toolgun would put them for a hit on the ground: the box's centre {@code maxObjectPos.y} above the
 * point, turned about the vertical.
 *
 * <p>Loaded by name ({@code ShipSchematics}) only with VS and VMod 1.9.x; the only server class that names VMod.
 */
public final class VmodShipSchematics implements ShipSchematics {
    /** VMod's settings take a log4j logger for what goes wrong inside its queue. */
    private static final org.apache.logging.log4j.Logger VMOD_LOG = org.apache.logging.log4j.LogManager.getLogger("Camafy/ship schematics");
    private static final int CLEAR_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
            | Block.UPDATE_MOVE_BY_PISTON;

    /**
     * A copy at once is VMod's own with its "may be interrupted between chunks" setting off: its queue then reads
     * every chunk of every ship and the entities in one call at the end of a server tick, and reports from that same
     * call, which is where {@code done} runs.
     */
    @Override
    public boolean copy(ServerLevel level, ServerPlayer actor, long shipId, CopyOptions options, Consumer<Copy> done) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        if (ship == null) return false;
        if (options.atOnce() && !fitsAtOnce(level, shipId)) {
            Camafy.LOGGER.warn("[Camafy] ship {} and what is joined to it are too large to copy within one tick (their boxes hold more than {} block positions)",
                    shipId, MAX_AT_ONCE_CELLS);
            return false;
        }
        VModShipSchematicV2 schematic = new VModShipSchematicV2();
        SchematicActionsQueue.CopySchematicSettings settings = new SchematicActionsQueue.CopySchematicSettings(
                true, true, !options.atOnce(), true, Set.of(), Set.of(), SchemCompatObj.INSTANCE, VMOD_LOG);
        return VModShipSchematicV2Kt.makeFrom(schematic, level, actor, UUID.randomUUID(), ship, settings, () -> {
            onServer(level, () -> done.accept(finishCopy(level, schematic, options)));
            return Unit.INSTANCE;
        });
    }

    @Override
    public boolean fitsAtOnce(ServerLevel level, long shipId) {
        long cells = 0;
        LongSet ids = new LongOpenHashSet(Ships.connected(level, shipId));
        ids.add(shipId);
        for (long id : ids) {
            LoadedServerShip ship = VsTyped.loadedServer(level, id);
            AABBic box = ship == null ? null : ship.getShipAABB();
            if (box == null) continue;
            // VMod reads a block more on every side
            cells += (box.maxX() - box.minX() + 2L) * (box.maxY() - box.minY() + 2L) * (box.maxZ() - box.minZ() + 2L);
            if (cells > MAX_AT_ONCE_CELLS) return false;
        }
        return true;
    }

    /**
     * Takes the entities the caller doesn't want out of VMod's copy before it becomes bytes: they are not in the
     * schematic, not in {@link Copy#entities()} and so not removed with the vehicle. An entry without an id (VMod
     * writes an empty one for an entity seated on another) or whose entity is no longer there is left as it is.
     */
    private static int filterEntities(ServerLevel level, VModShipSchematicV2 schematic, Predicate<Entity> wanted) {
        int left = 0;
        for (Map.Entry<Long, List<EntityItem>> ship : schematic.getEntityData().entrySet()) {
            List<EntityItem> kept = new ArrayList<>();
            for (EntityItem item : ship.getValue()) {
                CompoundTag tag = item.getTag();
                Entity entity = tag != null && tag.hasUUID("UUID") ? level.getEntity(tag.getUUID("UUID")) : null;
                if (entity == null || wanted.test(entity)) kept.add(item);
                else left++;
            }
            if (kept.size() != ship.getValue().size()) ship.setValue(kept);
        }
        return left;
    }

    @Nullable
    private static Copy finishCopy(ServerLevel level, VModShipSchematicV2 schematic, CopyOptions options) {
        try {
            IShipSchematicInfo info = schematic.getInfo();
            if (info == null || info.getShipsInfo().isEmpty()) return null;
            int left = options.entities() == null ? 0 : filterEntities(level, schematic, options.entities());
            ByteBuf buffer = ShipSchematic.writeSchematicToBuffer(schematic);
            if (buffer == null) return null;
            byte[] bytes = withCargo(level, ByteBufUtil.getBytes(buffer), ids(info));
            List<UUID> entities = new ArrayList<>();
            List<String> kinds = new ArrayList<>();
            for (List<EntityItem> list : schematic.getEntityData().values()) {
                for (EntityItem item : list) {
                    collectIds(item.getTag(), entities);
                    if (item.getTag() != null) kinds.add(item.getTag().getString("id"));
                }
            }
            Copy copy = new Copy(bytes, ids(info), blocks(schematic), half(info), entities);
            Camafy.LOGGER.info("[Camafy] ship schematic: {} ship(s), {} blocks, {} bytes, entities {}{}", copy.shipIds().length, copy.blocks(),
                    bytes.length, kinds, left == 0 ? "" : ", " + left + " left in the world");
            return copy;
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.error("[Camafy] reading VMod's copy of a ship failed", e);
            return null;
        }
    }

    /** An entity's id and its passengers' (a vehicle saves its riders inside its own tag). */
    private static void collectIds(@Nullable CompoundTag tag, List<UUID> out) {
        if (tag == null) return;
        if (tag.hasUUID("UUID")) out.add(tag.getUUID("UUID"));
        for (Tag passenger : tag.getList("Passengers", Tag.TAG_COMPOUND)) collectIds((CompoundTag) passenger, out);
    }

    @Override
    public void remove(ServerLevel level, Copy copy) {
        for (UUID id : copy.entities()) {
            Entity entity = level.getEntity(id);
            if (entity != null && !(entity instanceof Player)) {
                entity.ejectPassengers();
                entity.discard();
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (long id : copy.shipIds()) {
            LoadedServerShip ship = VsTyped.loadedServer(level, id);
            if (ship == null) continue;
            AABBic box = ship.getShipAABB();
            if (box != null) {
                // VS's box is exclusive at its maximum. Block entities go first, so a chest's onRemove finds nothing to spill.
                for (int x = box.minX(); x < box.maxX(); x++) {
                    for (int z = box.minZ(); z < box.maxZ(); z++) {
                        for (int y = box.minY(); y < box.maxY(); y++) {
                            pos.set(x, y, z);
                            BlockEntity be = level.getBlockEntity(pos);
                            if (be != null) {
                                if (be instanceof Container container) container.clearContent();
                                level.removeBlockEntity(pos);
                            }
                            if (!level.getBlockState(pos).isAir()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), CLEAR_FLAGS);
                        }
                    }
                }
            }
            try {
                ShipAssembler.INSTANCE.deleteShip(level, ship, false, false);
            } catch (RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] VS couldn't delete stored ship {} (its blocks are already gone): {}", id, e.toString());
            }
        }
    }

    @Override
    @Nullable
    public Info read(byte[] bytes) {
        IShipSchematic schematic = schematic(bytes);
        if (!(schematic instanceof IShipSchematicDataV1 data) || schematic.getInfo() == null) return null;
        return new Info(ids(schematic.getInfo()), blocks(data), half(schematic.getInfo()));
    }

    @Override
    public boolean paste(ServerLevel level, ServerPlayer actor, byte[] bytes, Vec3 ground, double yawRadians, Consumer<long[]> done) {
        IShipSchematic schematic = schematic(bytes);
        if (!(schematic instanceof IShipSchematicDataV1 data) || schematic.getInfo() == null) return false;
        Vector3d center = new Vector3d(ground.x, ground.y + schematic.getInfo().getMaxObjectPos().y, ground.z);
        SchematicActionsQueue.PasteSchematicSettings settings = new SchematicActionsQueue.PasteSchematicSettings(
                true, true, true, true, true, Set.of(), Set.of(), null, SchemCompatObj.INSTANCE, VMOD_LOG,
                (code, schem, player) -> {
                    Camafy.LOGGER.warn("[Camafy] VMod reported a problem ({}) placing a stored vehicle for {}", code,
                            player == null ? "?" : player.getGameProfile().getName());
                    return Unit.INSTANCE;
                });
        return VModShipSchematicV2Kt.placeAt(data, level, actor, UUID.randomUUID(), center, rotation(yawRadians), settings, ships -> {
            long[] ids = new long[ships.size()];
            for (int i = 0; i < ids.length; i++) ids[i] = ships.get(i).getId();
            onServer(level, () -> {
                handCargo(level, bytes, ids);
                seatPassengers(level, data, ids, true);
                done.accept(ids);
            });
            return Unit.INSTANCE;
        });
    }

    /** What other mods keep about the ships' blocks goes behind the schematic's bytes ({@code ShipCargo}). */
    private static byte[] withCargo(ServerLevel level, byte[] bytes, long[] shipIds) {
        if (!net.camacraft.camafy.compat.vs.ShipCargo.any()) return bytes;
        List<CompoundTag> perShip = new ArrayList<>();
        for (long id : shipIds) {
            LoadedServerShip ship = VsTyped.loadedServer(level, id);
            AABBic box = ship == null ? null : ship.getShipAABB();
            perShip.add(box == null ? null : net.camacraft.camafy.compat.vs.ShipCargo.copy(level, id,
                    new BlockPos(box.minX(), box.minY(), box.minZ()), new BlockPos(box.maxX() - 1, box.maxY() - 1, box.maxZ() - 1)));
        }
        return net.camacraft.camafy.compat.vs.ShipCargo.attach(bytes, perShip);
    }

    /** The pasted ships get back what was carried for them, ship by ship in the schematic's order. */
    /**
     * Puts the passengers of a pasted vehicle's entities back on their seats (0.1.92). VMod writes an entity with its
     * passengers inside it, as the game saves them, and {@link #remove} takes them out of the world with it; its paste
     * brings back the entity alone, so a mob in a minecart or a boat on a stored ship was gone for good. Each entity
     * of the schematic that carried passengers is looked for among the pasted ones (by its id, else one of its kind
     * at the pasted ships with nobody on it) and its passengers are loaded from the schematic onto it. One that
     * already has passengers is left alone, so a VMod that restores them itself is not doubled. Looked for once more
     * a second later when an entity was not there yet.
     */
    private static void seatPassengers(ServerLevel level, IShipSchematicDataV1 data, long[] shipIds, boolean again) {
        try {
            List<CompoundTag> carriers = new ArrayList<>();
            for (List<EntityItem> list : data.getEntityData().values()) {
                for (EntityItem item : list) {
                    CompoundTag tag = item.getTag();
                    if (tag != null && !tag.getList("Passengers", Tag.TAG_COMPOUND).isEmpty()) carriers.add(tag);
                }
            }
            if (carriers.isEmpty()) return;
            net.minecraft.world.phys.AABB area = null;
            for (long id : shipIds) {
                net.camacraft.camafy.compat.vs.ShipRef ref = Ships.byIdAny(level, id);
                net.minecraft.world.phys.AABB box = ref == null ? null : ref.worldAabb();
                if (box != null) area = area == null ? box : area.minmax(box);
            }
            Set<Entity> taken = new java.util.HashSet<>();
            int missing = 0;
            for (CompoundTag tag : carriers) {
                Entity carrier = tag.hasUUID("UUID") ? level.getEntity(tag.getUUID("UUID")) : null;
                if (carrier == null && area != null) {
                    String kind = tag.getString("id");
                    for (Entity candidate : level.getEntities((Entity) null, area.inflate(2.0), e -> e.getPassengers().isEmpty()
                            && kind.equals(String.valueOf(net.minecraft.world.entity.EntityType.getKey(e.getType()))))) {
                        if (!taken.contains(candidate)) {
                            carrier = candidate;
                            break;
                        }
                    }
                }
                if (carrier == null) {
                    missing++;
                    continue;
                }
                if (!taken.add(carrier) || !carrier.getPassengers().isEmpty()) continue;
                Entity seat = carrier;
                for (Tag one : tag.getList("Passengers", Tag.TAG_COMPOUND)) {
                    CompoundTag passenger = ((CompoundTag) one).copy();
                    // the one that was stored left the world with the ship; a second paste of the same file gets a new id
                    if (passenger.hasUUID("UUID") && level.getEntity(passenger.getUUID("UUID")) != null) passenger.remove("UUID");
                    Entity loaded = net.minecraft.world.entity.EntityType.loadEntityRecursive(passenger, level, e -> {
                        e.moveTo(seat.getX(), seat.getY(), seat.getZ(), e.getYRot(), e.getXRot());
                        return e;
                    });
                    if (loaded != null && level.tryAddFreshEntityWithPassengers(loaded)) loaded.startRiding(seat, true);
                }
            }
            if (missing > 0 && again) {
                net.minecraft.server.MinecraftServer server = level.getServer();
                server.tell(new net.minecraft.server.TickTask(server.getTickCount() + 20, () -> seatPassengers(level, data, shipIds, false)));
            } else if (missing > 0) {
                Camafy.LOGGER.warn("[Camafy] {} entity(ies) of a pasted vehicle that carried passengers were not found; their passengers are not back", missing);
            }
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] couldn't seat the passengers of a pasted vehicle: {}", e.toString());
        }
    }

    private static void handCargo(ServerLevel level, byte[] bytes, long[] shipIds) {
        net.minecraft.nbt.ListTag cargo = net.camacraft.camafy.compat.vs.ShipCargo.cargo(bytes);
        if (cargo == null) return;
        for (int i = 0; i < shipIds.length && i < cargo.size(); i++) {
            CompoundTag one = cargo.getCompound(i);
            if (one.isEmpty()) continue;
            LoadedServerShip ship = VsTyped.loadedServer(level, shipIds[i]);
            AABBic box = ship == null ? null : ship.getShipAABB();
            if (box == null) continue;
            net.camacraft.camafy.compat.vs.ShipCargo.paste(level, shipIds[i], new BlockPos(box.minX(), box.minY(), box.minZ()),
                    new BlockPos(box.maxX() - 1, box.maxY() - 1, box.maxZ() - 1), one);
        }
    }

    /** The toolgun's paste rotation for a hit on an upward face, turned {@code yaw} about it. */
    static Quaterniond rotation(double yaw) {
        Quaterniond fromUp = GetQuatFromDirKt.getQuatFromDir(new net.spaceeye.vmod.utils.Vector3d(0, 1, 0));
        return new Quaterniond().mul(new Quaterniond(new AxisAngle4d(yaw, 0, 1, 0))).mul(fromUp).normalize();
    }

    @Nullable
    private static IShipSchematic schematic(byte[] bytes) {
        try {
            return ShipSchematic.getSchematicFromBytes(net.camacraft.camafy.compat.vs.ShipCargo.strip(bytes));
        } catch (RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] couldn't read a ship schematic: {}", e.toString());
            return null;
        }
    }

    private static long[] ids(IShipSchematicInfo info) {
        List<IShipInfo> ships = info.getShipsInfo();
        long[] ids = new long[ships.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = ships.get(i).getId();
        return ids;
    }

    private static int blocks(IShipSchematicDataV1 data) {
        int count = 0;
        for (ChunkyBlockData<?> chunks : data.getBlockData().values()) {
            for (Map<BlockPos, ?> chunk : chunks.getBlocks().values()) count += chunk.size();
        }
        return count;
    }

    private static Vec3 half(IShipSchematicInfo info) {
        Vector3d max = info.getMaxObjectPos();
        return new Vec3(Math.abs(max.x), Math.abs(max.y), Math.abs(max.z));
    }

    private static void onServer(ServerLevel level, Runnable task) {
        if (level.getServer().isSameThread()) task.run();
        else level.getServer().execute(task);
    }
}
