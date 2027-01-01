package net.camacraft.camafy.compat.dimdoors;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Map;

/**
 * Dimensional Doors' copies of other mods' doors, whatever order the mods load in (0.1.171, patch
 * {@code dimdoors_every_door}; the mixins of {@code mixin.doorcopies} call {@link #registering} and {@link #beforeFreeze}).
 *
 * <p>Dimensional Doors 5.4.4 makes a dimensional copy ({@code dimdoors:block_ag_dim_<mod>_<door>} and the item
 * {@code item_ag_dim_...}) of every door that is in the block registry when its own blocks are registered. On Forge that
 * moment is its turn in the mod order, so a mod that registers after it gets no copies, and the order is not fixed: it
 * follows the dependencies the mods declare, and those of a mod that is not installed fall away. A client that left out a
 * mod the server has (Just Enough Items, which another door mod sorts itself before) had four mods' doors after
 * Dimensional Doors that the server had before it, lacked 11 blocks and 11 items, and was refused at login with "Missing
 * registry data".
 *
 * <p>Here the mod's own passes are run once more at the end of the blocks' and the items' round of register events, when
 * every mod has had its turn and the registry is still open: every door has its copy on the server and on every client,
 * and the set no longer depends on the order. Its own list of doors to leave out ({@code doorList} in its config) is
 * asked as before. Entries are only added: a world keeps every copy it has.
 */
public final class DoorCopies {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final String MAIN = "org.dimdev.dimdoors.DimensionalDoors";

    /** Whether Forge is posting its round of register events (the mod's registrars exist then). */
    private static boolean registering;
    private static boolean blocksDone, itemsDone;

    private DoorCopies() {}

    public static void registering(boolean now) {
        registering = now;
    }

    /** A Forge registry is about to close. */
    public static void beforeFreeze(Object registry) {
        if (!registering) return;
        boolean blocks = registry == ForgeRegistries.BLOCKS, items = registry == ForgeRegistries.ITEMS;
        if (!(blocks && !blocksDone) && !(items && !itemsDone)) return;
        if (blocks) blocksDone = true;
        else itemsDone = true;
        if (!Patches.isOn("dimdoors_every_door")) return;
        try {
            int before = blocks ? ForgeRegistries.BLOCKS.getKeys().size() : ForgeRegistries.ITEMS.getKeys().size();
            if (blocks) blocks();
            else items();
            int more = (blocks ? ForgeRegistries.BLOCKS.getKeys().size() : ForgeRegistries.ITEMS.getKeys().size()) - before;
            LOGGER.info("[Camafy] Dimensional Doors: {} more {} of doors whose mods register after it", more, blocks ? "blocks" : "items");
        } catch (Throwable e) {
            LOGGER.error("[Camafy] Dimensional Doors: the doors of mods that register after it get no copies ({}); a client and a "
                    + "server with other mod lists may then disagree on them", blocks ? "blocks" : "items", e);
        }
    }

    /** The mod's own pass over the block registry: it skips every door it has a copy of. */
    private static void blocks() throws Throwable {
        Class<?> main = Class.forName(MAIN);
        Class<?> type = Class.forName("org.dimdev.dimdoors.block.door.DimensionalDoorBlockRegistrar");
        Object registrar = MethodHandles.publicLookup().findStatic(main, "getDimensionalDoorBlockRegistrar", MethodType.methodType(type)).invoke();
        if (registrar == null) return;
        MethodHandle pass = MethodHandles.privateLookupIn(type, MethodHandles.lookup()).findVirtual(type, "init", MethodType.methodType(void.class));
        pass.invoke(registrar);
    }

    /**
     * The mod's pass over the item registry has no such check (it would register every copy again), so the doors' items
     * without a copy are handed to it one by one.
     */
    private static void items() throws Throwable {
        Class<?> main = Class.forName(MAIN);
        Class<?> type = Class.forName("org.dimdev.dimdoors.item.door.DimensionalDoorItemRegistrar");
        Class<?> registrarType = Class.forName("dev.architectury.registry.registries.Registrar");
        Object registrar = MethodHandles.publicLookup().findStatic(main, "getDimensionalDoorItemRegistrar", MethodType.methodType(type)).invoke();
        if (registrar == null) return;
        MethodHandles.Lookup inside = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
        Object registry = inside.findGetter(type, "registry", registrarType).invoke(registrar);
        MethodHandle handle = inside.findVirtual(type, "handleEntry", MethodType.methodType(void.class, registrarType, ResourceLocation.class, Item.class));
        for (Map.Entry<ResourceKey<Item>, Item> entry : new ArrayList<>(ForgeRegistries.ITEMS.getEntries())) {
            if (!(entry.getValue() instanceof BlockItem item) || !(item.getBlock() instanceof DoorBlock)) continue;
            ResourceLocation id = entry.getKey().location();
            if (id.getNamespace().equals("dimdoors")) continue;
            ResourceLocation copy = new ResourceLocation("dimdoors", "item_ag_dim_" + id.getNamespace() + "_" + id.getPath());
            if (ForgeRegistries.ITEMS.containsKey(copy)) continue;
            handle.invoke(registrar, registry, id, entry.getValue());
        }
    }

    /** For tests: whether both passes ran. */
    public static boolean done() {
        return blocksDone && itemsDone;
    }
}
