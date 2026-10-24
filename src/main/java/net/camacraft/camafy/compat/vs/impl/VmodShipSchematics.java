package net.camacraft.camafy.compat.vs.impl;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import kotlin.Unit;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipSchematics;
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

    @Override
    public boolean copy(ServerLevel level, ServerPlayer actor, long shipId, Consumer<Copy> done) {
        LoadedServerShip ship = VsTyped.loadedServer(level, shipId);
        if (ship == null) return false;
        VModShipSchematicV2 schematic = new VModShipSchematicV2();
        SchematicActionsQueue.CopySchematicSettings settings = new SchematicActionsQueue.CopySchematicSettings(
                true, true, true, true, Set.of(), Set.of(), SchemCompatObj.INSTANCE, VMOD_LOG);
        return VModShipSchematicV2Kt.makeFrom(schematic, level, actor, UUID.randomUUID(), ship, settings, () -> {
            onServer(level, () -> done.accept(finishCopy(schematic)));
            return Unit.INSTANCE;
        });
    }

    @Nullable
    private static Copy finishCopy(VModShipSchematicV2 schematic) {
        try {
            IShipSchematicInfo info = schematic.getInfo();
            if (info == null || info.getShipsInfo().isEmpty()) return null;
            ByteBuf buffer = ShipSchematic.writeSchematicToBuffer(schematic);
            if (buffer == null) return null;
            byte[] bytes = ByteBufUtil.getBytes(buffer);
            List<UUID> entities = new ArrayList<>();
            List<String> kinds = new ArrayList<>();
            for (List<EntityItem> list : schematic.getEntityData().values()) {
                for (EntityItem item : list) {
                    collectIds(item.getTag(), entities);
                    if (item.getTag() != null) kinds.add(item.getTag().getString("id"));
                }
            }
            Copy copy = new Copy(bytes, ids(info), blocks(schematic), half(info), entities);
            Camafy.LOGGER.info("[Camafy] ship schematic: {} ship(s), {} blocks, {} bytes, entities {}", copy.shipIds().length, copy.blocks(),
                    bytes.length, kinds);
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
            onServer(level, () -> done.accept(ids));
            return Unit.INSTANCE;
        });
    }

    /** The toolgun's paste rotation for a hit on an upward face, turned {@code yaw} about it. */
    static Quaterniond rotation(double yaw) {
        Quaterniond fromUp = GetQuatFromDirKt.getQuatFromDir(new net.spaceeye.vmod.utils.Vector3d(0, 1, 0));
        return new Quaterniond().mul(new Quaterniond(new AxisAngle4d(yaw, 0, 1, 0))).mul(fromUp).normalize();
    }

    @Nullable
    private static IShipSchematic schematic(byte[] bytes) {
        try {
            return ShipSchematic.getSchematicFromBytes(bytes);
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
