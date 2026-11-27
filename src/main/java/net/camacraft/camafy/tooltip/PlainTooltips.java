package net.camacraft.camafy.tooltip;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Items whose tooltip is only their name and their own lore (0.1.132). A server marks a stack it hands out
 * ({@link #mark}: the boolean {@value #TAG} in its NBT, which travels with the item); every client with Camafy then
 * shows that stack's tooltip as its name, the lines of its {@code display.Lore} and nothing else: no line another mod
 * adds ({@code ItemTooltipEvent}, Forge's tooltip components such as pictures), no attribute, enchantment or hint
 * lines, and no advanced-tooltip lines (item id, durability, NBT count) unless the player has advanced tooltips on
 * (F3+H). Meant for the items a hub or a lobby gives that do something when used: a menu compass, a leave bed.
 *
 * <p>Library code: nothing changes until a server marks an item. A client turns it off with {@code [tooltips]
 * plainItems} in {@code camafy-client.toml}; {@code [tooltips] hideLines} removes chosen lines from every item.
 *
 * @since 0.1.132
 */
public final class PlainTooltips {
    /** The NBT key of the mark. */
    public static final String TAG = "camafy:plain_tooltip";

    private PlainTooltips() {}

    /** Marks the stack plain and gives it back (nothing for an empty stack). */
    public static ItemStack mark(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) stack.getOrCreateTag().putBoolean(TAG, true);
        return stack;
    }

    /** Takes the mark off again. */
    public static void unmark(ItemStack stack) {
        CompoundTag tag = stack == null ? null : stack.getTag();
        if (tag == null) return;
        tag.remove(TAG);
        if (tag.isEmpty()) stack.setTag(null);
    }

    /** Whether the stack is marked plain. */
    public static boolean isPlain(ItemStack stack) {
        CompoundTag tag = stack == null || stack.isEmpty() ? null : stack.getTag();
        return tag != null && tag.getBoolean(TAG);
    }

    /**
     * The NBT key of a stack's own lines to hide (0.1.132): a list of patterns in the form of {@code [tooltips] hideLines}
     * (plain text, {@code key:<translation key>}, {@code /regex/}), applied to that stack only, so one handed-out stick
     * loses a line ("Placeable") while every other stick keeps it. Works with plain {@code /give}:
     * {@code /give @p minecraft:book{"camafy:hide_lines":["key:message.supplementaries.placeable"]}}.
     */
    public static final String HIDE_TAG = "camafy:hide_lines";

    /** The stack's own patterns of lines to hide, in order (empty when it has none). */
    public static List<String> hideLinesOf(ItemStack stack) {
        CompoundTag tag = stack == null || stack.isEmpty() ? null : stack.getTag();
        if (tag == null || !tag.contains(HIDE_TAG, Tag.TAG_LIST)) return List.of();
        ListTag list = tag.getList(HIDE_TAG, Tag.TAG_STRING);
        List<String> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String s = list.getString(i);
            if (!s.isBlank()) out.add(s);
        }
        return out;
    }

    /** Sets the stack's own patterns of lines to hide (an empty list takes the key off) and gives the stack back. */
    public static ItemStack hideLines(ItemStack stack, List<String> patterns) {
        if (stack == null || stack.isEmpty()) return stack;
        CompoundTag tag = stack.getOrCreateTag();
        ListTag list = new ListTag();
        for (String p : patterns) if (p != null && !p.isBlank()) list.add(net.minecraft.nbt.StringTag.valueOf(p.strip()));
        if (list.isEmpty()) {
            tag.remove(HIDE_TAG);
            if (tag.isEmpty()) stack.setTag(null);
        } else {
            tag.put(HIDE_TAG, list);
        }
        return stack;
    }

    /** The text of each line of the stack's own lore ({@code display.Lore}), in order. */
    public static List<String> loreTexts(ItemStack stack) {
        List<String> out = new ArrayList<>();
        CompoundTag display = stack == null ? null : stack.getTagElement("display");
        if (display == null || !display.contains("Lore", Tag.TAG_LIST)) return out;
        ListTag lore = display.getList("Lore", Tag.TAG_STRING);
        for (int i = 0; i < lore.size(); i++) {
            try {
                Component line = Component.Serializer.fromJson(lore.getString(i));
                if (line != null) out.add(line.getString());
            } catch (RuntimeException ignored) {
                // a line the game can't read either: it shows nothing for it
            }
        }
        return out;
    }
}
