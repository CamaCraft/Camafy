package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Enigmatic Graves' own classes, reached by name (Camafy doesn't depend on the mod). Its graves are entities
 * ({@code content.GraveEntity}) holding a list of {@code IGraveData}: the player's inventory as saved inventory slots
 * ({@code PlayerInventoryGraveData}: {@code data}, a {@link ListTag} of slots 0-35 for the inventory, 100-103 for the
 * armour, 150 for the off hand, and {@code remainingItems}, drops no slot held), the Curios slots, the experience. Only
 * the owner opens one (right click or sneaking onto it), which hands everything back and removes it; it never expires.
 * The mod keeps a copy of each death in {@code WorldGraveData} for its {@code /restoregrave} command.
 *
 * <p>Read once; {@link #ready()} is false when a member is missing (another version), and then nothing here is used.
 * Written for Enigmatic Graves 1.8 (the fork the main pack runs); another version stands down unless
 * {@code -Dcamafy.graveRulesAnyVersion=true}.
 */
final class GraveAccess {
    static final String GRAVE_CLASS = "dev.quarris.enigmaticgraves.content.GraveEntity";

    private static volatile boolean looked;
    private static boolean ready;

    static Class<?> grave;
    private static Method ownerUuid;
    private static Method ownerName;
    private static Method setContents;
    private static Constructor<?> newGrave;
    private static Field contents;
    private static Field restored;

    static Class<?> inventoryData;
    private static Constructor<?> newInventoryData;
    private static Method addRemaining;
    private static Field slots;
    private static Field remaining;

    private static Field latestEntry;
    private static Method spawnPosition;
    private static Method worldData;
    private static Method entriesFor;

    private static Field entryInventory;
    private static Field entryGrave;
    private static Field entryTime;
    private static Field entryData;

    private GraveAccess() {}

    /** Whether every member below was found. Looked up once, on the first call. */
    static boolean ready() {
        if (!looked) look();
        return ready;
    }

    private static synchronized void look() {
        if (looked) return;
        try {
            if (!ModList.get().isLoaded("enigmaticgraves")) return;
            String version = ModList.get().getModContainerById("enigmaticgraves")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("?");
            if (!version.startsWith("1.8.") && !Boolean.getBoolean("camafy.graveRulesAnyVersion")) {
                Camafy.LOGGER.warn("[Camafy] Enigmatic Graves {} is not the 1.8 the grave rules are written for: they stand down "
                        + "(-Dcamafy.graveRulesAnyVersion=true tries anyway)", version);
                return;
            }
            grave = Class.forName(GRAVE_CLASS);
            ownerUuid = grave.getMethod("getOwnerUUID");
            ownerName = grave.getMethod("getOwnerName");
            setContents = grave.getMethod("setContents", List.class);
            newGrave = grave.getConstructor(Player.class);
            contents = open(grave.getDeclaredField("contents"));
            restored = open(grave.getDeclaredField("restored"));

            inventoryData = Class.forName("dev.quarris.enigmaticgraves.grave.data.PlayerInventoryGraveData");
            newInventoryData = inventoryData.getConstructor(Inventory.class, Collection.class);
            addRemaining = inventoryData.getMethod("addRemaining", Collection.class);
            slots = open(inventoryData.getDeclaredField("data"));
            remaining = open(inventoryData.getDeclaredField("remainingItems"));

            Class<?> manager = Class.forName("dev.quarris.enigmaticgraves.grave.GraveManager");
            latestEntry = manager.getField("latestGraveEntry");
            spawnPosition = manager.getMethod("getSpawnPosition", Level.class, Vec3.class, BlockPos.MutableBlockPos.class);
            worldData = manager.getMethod("getWorldGraveData", LevelAccessor.class);
            Class<?> world = Class.forName("dev.quarris.enigmaticgraves.grave.WorldGraveData");
            entriesFor = world.getMethod("getGraveEntriesForPlayer", UUID.class);

            Class<?> entry = Class.forName("dev.quarris.enigmaticgraves.grave.PlayerGraveEntry");
            entryInventory = entry.getField("inventory");
            entryGrave = entry.getField("graveUUID");
            entryTime = entry.getField("timestamp");
            entryData = entry.getField("dataList");
            ready = true;
            Camafy.LOGGER.info("[Camafy] grave rules ready for Enigmatic Graves {}", version);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] Enigmatic Graves is not the version the grave rules know; they stand down: {}", e.toString());
        } finally {
            looked = true;
        }
    }

    private static Field open(Field f) {
        f.setAccessible(true);
        return f;
    }

    static boolean isGrave(@Nullable Entity entity) {
        return entity != null && ready() && grave.isInstance(entity);
    }

    @Nullable
    static UUID owner(Entity grave) {
        try {
            return (UUID) ownerUuid.invoke(grave);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    static String ownerName(Entity grave) {
        try {
            Object name = ownerName.invoke(grave);
            return name == null || name.toString().isEmpty() ? "someone" : name.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "someone";
        }
    }

    /** The grave's own list of what it holds (the live list, changed in place). */
    @SuppressWarnings("unchecked")
    static List<Object> contents(Entity grave) throws ReflectiveOperationException {
        Object list = contents.get(grave);
        return list instanceof List<?> l ? (List<Object>) l : List.of();
    }

    /** The saved inventory slots of a {@code PlayerInventoryGraveData}, changed in place. */
    static ListTag slots(Object inventoryData) throws ReflectiveOperationException {
        return (ListTag) slots.get(inventoryData);
    }

    /** The drops no slot held, of a {@code PlayerInventoryGraveData}, changed in place. */
    @SuppressWarnings("unchecked")
    static List<ItemStack> remaining(Object inventoryData) throws ReflectiveOperationException {
        Object list = remaining.get(inventoryData);
        return list instanceof List<?> l ? (List<ItemStack>) l : List.of();
    }

    /** The death record the mod keeps for this grave's owner, or null (none, or the command's copy is gone). */
    @Nullable
    static Object record(Level level, UUID owner, UUID graveId) {
        try {
            Object data = worldData.invoke(null, level);
            if (data == null) return null;
            Object entries = entriesFor.invoke(data, owner);
            if (!(entries instanceof Iterable<?> list)) return null;
            for (Object entry : list) {
                if (graveId.equals(entryGrave.get(entry))) return entry;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
        return null;
    }

    static long recordTime(Object record) {
        try {
            Object t = entryTime.get(record);
            return t instanceof Date d ? d.getTime() : 0L;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0L;
        }
    }

    @SuppressWarnings("unchecked")
    static List<Object> recordData(Object record) throws ReflectiveOperationException {
        Object list = entryData.get(record);
        return list instanceof List<?> l ? (List<Object>) l : List.of();
    }

    /** The world's grave records, marked to be saved after a change. */
    static void recordsChanged(Level level) {
        try {
            Object data = worldData.invoke(null, level);
            if (data instanceof net.minecraft.world.level.saveddata.SavedData saved) saved.setDirty();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // the records' copy just isn't saved early; the mod saves it with the world
        }
    }

    /** The grave the mod is about to make for the death in progress (its single static slot), or null. */
    @Nullable
    static Object pending() {
        try {
            return latestEntry.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    static void clearPending() {
        try {
            latestEntry.set(null, null);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // nothing to clear
        }
    }

    /** The player whose inventory the pending grave was prepared from, or null. */
    @Nullable
    static Player pendingPlayer(Object entry) {
        try {
            Object inv = entryInventory.get(entry);
            return inv instanceof Inventory i ? i.player : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** A new grave entity for this player (not yet in the world), holding a saved inventory of the given drops. */
    @Nullable
    static Entity newGrave(Player owner, Collection<?> drops) throws ReflectiveOperationException {
        Object inv = newInventoryData.newInstance(owner.getInventory(), drops);
        addRemaining.invoke(inv, drops);
        Entity grave = (Entity) newGrave.newInstance(owner);
        setContents.invoke(grave, new java.util.ArrayList<>(List.of(inv)));
        return grave;
    }

    /** Where the mod would put a grave for a death here; true when that place needs a floor block under it. */
    static boolean spawnPosition(Level level, Vec3 at, BlockPos.MutableBlockPos out) throws ReflectiveOperationException {
        return (Boolean) spawnPosition.invoke(null, level, at, out);
    }

    /** Marks the grave as handed back, so its removal is quiet ("removed without being restored" otherwise). */
    static void markRestored(Entity grave) {
        try {
            restored.setBoolean(grave, true);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // the mod logs one warning line
        }
    }
}
