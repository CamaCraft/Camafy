package net.camacraft.camafy.client.tooltip;

import com.mojang.datafixers.util.Either;
import net.camacraft.camafy.tooltip.PlainTooltips;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RenderTooltipEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Clean tooltips on the client (0.1.132): an item marked plain by its server ({@link PlainTooltips}) shows its name
 * and its lore only, and every item loses the lines {@code [tooltips] hideLines} names. Both run last
 * ({@link EventPriority#LOWEST}), so the lines other mods add are there to take out: on the tooltip's lines
 * ({@code ItemTooltipEvent}) and on what is drawn ({@code RenderTooltipEvent.GatherComponents}, where mods add
 * pictures and lines of their own). An item's name (the first line) and the lines of its own lore are always kept.
 */
public final class CleanTooltips {
    /** Tooltips changed since the game started, for tests. */
    static long plainShown, linesHidden;

    private CleanTooltips() {}

    /** Called once from {@code CamafyClient}. */
    public static void init(IEventBus forge) {
        forge.addListener(EventPriority.LOWEST, CleanTooltips::onTooltip);
        forge.addListener(EventPriority.LOWEST, CleanTooltips::onGather);
    }

    private static boolean plain(ItemStack stack) {
        return TooltipConfig.plainItems() && PlainTooltips.isPlain(stack);
    }

    /** Compiled per-item patterns by their text, so a hovered stack does not compile its regexes every frame. */
    private static final java.util.Map<String, TooltipConfig.LinePattern> OWN = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * The lines to hide on this stack: the pack's {@code [tooltips] hideLines} and the stack's own
     * ({@link PlainTooltips#HIDE_TAG}, that stack only). Empty for nearly every stack: no allocation then.
     */
    static List<TooltipConfig.LinePattern> hideFor(ItemStack stack) {
        List<TooltipConfig.LinePattern> pack = TooltipConfig.hideLines();
        if (!TooltipConfig.plainItems()) return pack;
        List<String> own = PlainTooltips.hideLinesOf(stack);
        if (own.isEmpty()) return pack;
        List<TooltipConfig.LinePattern> out = new ArrayList<>(pack.size() + own.size());
        out.addAll(pack);
        for (String raw : own) {
            if (OWN.size() > 512) OWN.clear();
            TooltipConfig.LinePattern p = OWN.computeIfAbsent(raw, TooltipConfig.LinePattern::of);
            if (p != null) out.add(p);
        }
        return out;
    }

    static void onTooltip(ItemTooltipEvent e) {
        List<Component> tip = e.getToolTip();
        if (tip.isEmpty()) return;
        ItemStack stack = e.getItemStack();
        boolean plain = plain(stack);
        List<TooltipConfig.LinePattern> hide = hideFor(stack);
        if (!plain && hide.isEmpty()) return;
        List<Component> kept = filter(tip, stack, plain, e.getFlags().isAdvanced(), hide);
        if (kept.size() == tip.size()) return;
        if (plain) plainShown++;
        else linesHidden += tip.size() - kept.size();
        tip.clear();
        tip.addAll(kept);
    }

    /**
     * The lines a tooltip keeps: the first (the name); lines of the stack's own lore; for a plain stack nothing else
     * but the game's advanced lines while those are on; for any other stack every line no {@code hideLines} entry
     * names. Exposed for tests.
     */
    public static List<Component> filter(List<Component> tip, ItemStack stack, boolean plain, boolean advanced, List<TooltipConfig.LinePattern> hide) {
        List<Component> out = new ArrayList<>(tip.size());
        if (tip.isEmpty()) return out;
        out.add(tip.get(0));
        List<String> lore = PlainTooltips.loreTexts(stack);
        String id = idOf(stack);
        for (int i = 1; i < tip.size(); i++) {
            Component line = tip.get(i);
            String text = line.getString();
            if (lore.remove(text)) {
                out.add(line);
                continue;
            }
            if (plain) {
                if (advanced && advancedLine(line, text, id)) out.add(line);
                continue;
            }
            if (!hidden(hide, text, line)) out.add(line);
        }
        return out;
    }

    static void onGather(RenderTooltipEvent.GatherComponents e) {
        ItemStack stack = e.getItemStack();
        if (stack.isEmpty()) return;
        boolean plain = plain(stack);
        List<TooltipConfig.LinePattern> hide = hideFor(stack);
        if (!plain && hide.isEmpty()) return;
        List<Either<FormattedText, TooltipComponent>> els = e.getTooltipElements();
        if (els.isEmpty()) return;
        boolean advanced = Minecraft.getInstance().options.advancedItemTooltips;
        List<String> lore = PlainTooltips.loreTexts(stack);
        String id = idOf(stack);
        List<Either<FormattedText, TooltipComponent>> out = new ArrayList<>(els.size());
        out.add(els.get(0));
        for (int i = 1; i < els.size(); i++) {
            Either<FormattedText, TooltipComponent> el = els.get(i);
            if (el.right().isPresent()) {
                if (!plain) out.add(el);   // a picture (a bundle's items, a map, food icons): a plain item has none
                continue;
            }
            FormattedText text = el.left().orElse(FormattedText.EMPTY);
            String s = text.getString();
            Component c = text instanceof Component comp ? comp : null;
            if (lore.remove(s)) {
                out.add(el);
                continue;
            }
            if (plain) {
                if (advanced && advancedLine(c, s, id)) out.add(el);
                continue;
            }
            if (!hidden(hide, s, c)) out.add(el);
        }
        if (out.size() == els.size()) return;
        els.clear();
        els.addAll(out);
    }

    private static boolean hidden(List<TooltipConfig.LinePattern> hide, String text, @Nullable Component line) {
        for (TooltipConfig.LinePattern p : hide) if (p.matches(text, line)) return true;
        return false;
    }

    /** One of the lines the game adds with advanced tooltips on: the durability, the item's id, the NBT count. */
    private static boolean advancedLine(@Nullable Component line, String text, String id) {
        if (text.equals(id)) return true;
        if (line != null && line.getContents() instanceof TranslatableContents t) {
            return t.getKey().equals("item.durability") || t.getKey().equals("item.nbt_tags");
        }
        return false;
    }

    private static String idOf(ItemStack stack) {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    /** For tests: plain tooltips shown and lines taken out since the game started. */
    public static long[] counts() {
        return new long[] {plainShown, linesHidden};
    }
}
