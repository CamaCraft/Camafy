package net.camacraft.camafy.compat.usefulbackpacks;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.function.Supplier;

/**
 * No backpack inside a backpack by way of another container (0.1.106; {@code -Dcamafy.backpackNesting=false} leaves
 * the mixins out). Useful Backpacks refuses a backpack in a backpack's slot while its {@code allowStackingBackpacks} is
 * off, but looks only at the item itself: a shulker box or a bundle holding a backpack went in, and a shulker box
 * holding a bundle holding one, and with them the backpacks' whole contents. Here an item also counts when its own data
 * holds a backpack: any item record (a compound with an {@code id}) anywhere in its tag, up to {@value #MAX_DEPTH}
 * levels down, whose item is one of Useful Backpacks' ({@code api.Backpack}). Asked by Camafy's hooks in the backpack's
 * slot ({@code BackpackSlot.mayPlace}, which a click, a shift-click and a drag all ask) and in the pick-up into a
 * backpack ({@code ItemPickupCommonEventHandler.insertInBackpacks}), and only while Useful Backpacks' own rule refuses
 * backpacks. Only with Useful Backpacks 2.
 */
public final class BackpackNesting {
    private static final int MAX_DEPTH = 12;
    private static volatile Class<?> backpack;
    private static volatile boolean looked;
    private static Object config;
    private static Method allow;

    private BackpackNesting() {}

    /** Whether this stack is an item whose contents hold a backpack (a backpack itself is Useful Backpacks' own rule). */
    public static boolean holdsBackpack(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return false;
        Class<?> type = backpackType();
        if (type == null) return false;
        return holds(stack.getTag(), type, 0);
    }

    /** Useful Backpacks' {@code allowStackingBackpacks} is off (its default): backpacks may not hold backpacks. */
    public static boolean backpacksRefused() {
        try {
            if (allow == null) {
                Class<?> c = Class.forName("info.u_team.useful_backpacks.config.CommonConfig");
                config = c.getMethod("getInstance").invoke(null);
                allow = c.getMethod("allowStackingBackpacks");
            }
            Object value = allow.invoke(config);
            Object v = value instanceof Supplier<?> s ? s.get() : value;
            return !Boolean.TRUE.equals(v);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true; // its setting can't be read: keep the rule, as the mod's default does
        }
    }

    private static boolean holds(Tag tag, Class<?> type, int depth) {
        if (depth > MAX_DEPTH) return false;
        if (tag instanceof CompoundTag c) {
            if (depth > 0 && c.contains("id", Tag.TAG_STRING)) {
                ResourceLocation id = ResourceLocation.tryParse(c.getString("id"));
                if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                    Item item = BuiltInRegistries.ITEM.get(id);
                    if (type.isInstance(item)) return true;
                }
            }
            for (String key : c.getAllKeys()) {
                Tag child = c.get(key);
                if ((child instanceof CompoundTag || child instanceof ListTag) && holds(child, type, depth + 1)) return true;
            }
        } else if (tag instanceof ListTag list) {
            if (list.getElementType() != Tag.TAG_COMPOUND && list.getElementType() != Tag.TAG_LIST) return false;
            for (Tag child : list) {
                if (holds(child, type, depth + 1)) return true;
            }
        }
        return false;
    }

    private static Class<?> backpackType() {
        if (!looked) {
            try {
                backpack = Class.forName("info.u_team.useful_backpacks.api.Backpack");
            } catch (ClassNotFoundException | LinkageError e) {
                backpack = null;
            }
            looked = true;
        }
        return backpack;
    }
}
