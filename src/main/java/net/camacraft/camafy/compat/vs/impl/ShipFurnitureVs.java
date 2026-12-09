package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.vs.ShipFurniture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3dc;
import org.valkyrienskies.mod.common.assembly.VSAssemblyEvents;
import org.valkyrienskies.mod.common.entity.handling.DefaultShipyardEntityHandler;
import org.valkyrienskies.mod.common.entity.handling.VSEntityManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Valkyrien Skies' side of {@link ShipFurniture} (patch {@code ship_cushions}): the furniture types paired with VS's
 * shipyard handler, and furniture carried along when VS's assembler moves the blocks it rests on into a ship.
 *
 * <p>VS 2.4.11's {@code ShipAssembler.moveBlocksFromTo} (assembly from the world, a ship split in two) moves blocks and
 * nothing standing on them: a cushion on an assembled block stayed where the block had been, over nothing, and dropped as
 * an item at its next check. Before the copy ({@code VSAssemblyEvents.beforeCopy}) the furniture whose block below is
 * among the moved ones is noted in the move's own data ({@code tempData}); once the blocks are in the new ship
 * ({@code onPasteAfterBlocksAreLoaded}) each piece is put the same offset from its block there: the move's two centres
 * ({@code centerPosition}: where the blocks were, where they are) differ by whole blocks, and the new ship starts at the
 * place and turn the blocks had, so a cushion keeps its facing.
 */
public final class ShipFurnitureVs {
    private static final String KEY = "camafy:ship_furniture";

    private ShipFurnitureVs() {}

    /** Pairs each type with VS's shipyard handler; the types' ids, for the log. */
    public static List<String> keepInShipyard(List<EntityType<?>> types) {
        List<String> names = new ArrayList<>();
        for (EntityType<?> type : types) {
            VSEntityManager.INSTANCE.pair(type, DefaultShipyardEntityHandler.INSTANCE);
            names.add(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(type)));
        }
        return names;
    }

    /** Listens to VS's assembler, once per game. */
    public static void followAssembly() {
        VSAssemblyEvents.INSTANCE.getBeforeCopy().on((Consumer<VSAssemblyEvents.BeforeCopy>) ShipFurnitureVs::beforeCopy);
        VSAssemblyEvents.INSTANCE.getOnPasteAfterBlocksAreLoaded().on(
                (Consumer<VSAssemblyEvents.OnPasteAfterBlocksAreLoaded>) ShipFurnitureVs::afterPaste);
    }

    private static void beforeCopy(VSAssemblyEvents.BeforeCopy event) {
        try {
            Set<BlockPos> blocks = event.getBlockPositions();
            ServerLevel level = event.getLevel();
            if (blocks == null || blocks.isEmpty() || level == null) return;
            Vector3dc min = event.getMinPos(), max = event.getMaxPos();
            AABB box = new AABB(Math.min(min.x(), max.x()) - 1.0, Math.min(min.y(), max.y()) - 1.0, Math.min(min.z(), max.z()) - 1.0,
                    Math.max(min.x(), max.x()) + 2.0, Math.max(min.y(), max.y()) + 3.0, Math.max(min.z(), max.z()) + 2.0);
            ListTag list = new ListTag();
            for (Entity e : level.getEntities((Entity) null, box, e -> ShipFurniture.isFurniture(e.getType()))) {
                // the block it rests on: just under its feet
                BlockPos under = BlockPos.containing(e.getX(), e.getY() - 0.01, e.getZ());
                if (!blocks.contains(under)) continue;
                CompoundTag one = new CompoundTag();
                one.putUUID("id", e.getUUID());
                one.putDouble("x", e.getX());
                one.putDouble("y", e.getY());
                one.putDouble("z", e.getZ());
                list.add(one);
            }
            if (list.isEmpty()) return;
            CompoundTag tag = new CompoundTag();
            tag.put("furniture", list);
            event.getTempData().put(KEY, tag);
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] ship furniture: couldn't note what rests on an assembled ship's blocks: {}", e.toString());
        }
    }

    private static void afterPaste(VSAssemblyEvents.OnPasteAfterBlocksAreLoaded event) {
        try {
            Map<String, ? extends CompoundTag> data = event.getTempData();
            CompoundTag tag = data == null ? null : data.get(KEY);
            if (tag == null || event.getCenterPosition() == null) return;
            ServerLevel level = event.getLevel();
            Vector3dc from = event.getCenterPosition().getFirst(), to = event.getCenterPosition().getSecond();
            double dx = Math.round(to.x() - from.x()), dy = Math.round(to.y() - from.y()), dz = Math.round(to.z() - from.z());
            int moved = 0, missed = 0;
            for (Tag t : tag.getList("furniture", Tag.TAG_COMPOUND)) {
                CompoundTag one = (CompoundTag) t;
                UUID id = one.getUUID("id");
                Entity e = level.getEntity(id);
                double x = one.getDouble("x"), y = one.getDouble("y"), z = one.getDouble("z");
                if (e == null || e.isRemoved() || Math.abs(e.getX() - x) + Math.abs(e.getY() - y) + Math.abs(e.getZ() - z) > 0.01) {
                    missed++;
                    continue;
                }
                BlockPos under = BlockPos.containing(x + dx, y + dy - 0.01, z + dz);
                if (level.getBlockState(under).isAir()) {
                    missed++;
                    continue;
                }
                e.teleportTo(x + dx, y + dy, z + dz);
                moved++;
            }
            if (moved + missed > 0) {
                Camafy.LOGGER.info("[Camafy] ship furniture: {} carried onto ship {}{}", moved,
                        event.getNewShip() == null ? "?" : event.getNewShip().getId(), missed > 0 ? " (" + missed + " not found where they were)" : "");
            }
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] ship furniture: couldn't carry what rested on an assembled ship's blocks: {}", e.toString());
        }
    }
}
