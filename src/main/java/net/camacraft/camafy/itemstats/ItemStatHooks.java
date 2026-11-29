package net.camacraft.camafy.itemstats;

import net.camacraft.camafy.itemstats.ItemStatRules.Change;
import net.camacraft.camafy.itemstats.ItemStatRules.Resolved;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.TierSortingRegistry;
import net.minecraftforge.event.ItemAttributeModifierEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Where the item stat rules reach the game (0.1.134, patch {@code item_stats}; the rules are {@link ItemStats#rules()},
 * the same on a server and on its clients). Each hook first asks whether any rule names its stat at all, so a server
 * without rules pays one field read.
 * <ul>
 * <li><b>Attributes</b> (attack damage, speed and knockback, armour, toughness, knockback resistance): Forge's
 * {@code ItemAttributeModifierEvent}, which every {@code ItemStack.getAttributeModifiers} goes through on both sides
 * (what an entity gets from its hands and armour, the tooltip, Better Combat's off hand). The item's own additive
 * modifiers of the attribute are replaced by one of the same id holding the tuned amount, so the tooltip line stays the
 * item's own. Heard at HIGH priority: a mod that scales the item's values by the stack (Quality Finds' quality) scales
 * the tuned value.</li>
 * <li><b>Durability</b>: the answer of {@code ItemStack.getMaxDamage} (after the item's own, stack-sensitive one), and
 * {@code ItemStack.getDamageValue} held under it, so an item worn beyond a lowered durability has one use left instead
 * of breaking by the change.</li>
 * <li><b>Mining speed</b>: Forge's {@code PlayerEvent.BreakSpeed} where the item in hand is the tool for the block.</li>
 * <li><b>Mining level</b>: Forge's {@code PlayerEvent.HarvestCheck} for the blocks the item in hand is the tool for, by
 * Forge's tier order.</li>
 * <li><b>Enchantability</b>: the answer of {@code ItemStack.getEnchantmentValue}.</li>
 * </ul>
 * A set value is the item's base: what the stack adds to its item's own number (a quality) still scales it.
 */
public final class ItemStatHooks {
    private static final ItemStat[] ATTRIBUTES;

    static {
        List<ItemStat> a = new ArrayList<>();
        for (ItemStat s : ItemStat.VALUES) if (s.isAttribute()) a.add(s);
        ATTRIBUTES = a.toArray(new ItemStat[0]);
    }

    private ItemStatHooks() {}

    /** The game's own ids of an item's base attack damage and speed (the tooltip knows those lines by the very objects). */
    private abstract static class BaseIds extends Item {
        private BaseIds() {
            super(new Properties());
        }

        static UUID damage() {
            return BASE_ATTACK_DAMAGE_UUID;
        }

        static UUID speed() {
            return BASE_ATTACK_SPEED_UUID;
        }
    }

    // ------------------------------------------------------------------ attributes

    public static void onAttributes(ItemAttributeModifierEvent event) {
        ItemStatRules rules = ItemStats.rules();
        if (!rules.hasAttributes()) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        Resolved resolved = rules.resolve(stack.getItem());
        if (!resolved.anyAttribute()) return;
        EquipmentSlot slot = event.getSlotType();
        for (ItemStat stat : ATTRIBUTES) {
            Change change = resolved.get(stat);
            if (change == null) continue;
            Attribute attribute = stat.attribute();
            if (attribute == null) continue;
            double sum = 0;
            AttributeModifier first = null;
            List<AttributeModifier> own = null;
            for (AttributeModifier m : event.getModifiers().get(attribute)) {
                if (m.getOperation() != AttributeModifier.Operation.ADDITION) continue;
                if (own == null) own = new ArrayList<>(2);
                own.add(m);
                sum += m.getAmount();
                if (first == null) first = m;
            }
            if (own == null) {
                // the item gives none of it in this slot: a set value goes to the item's own slot, a multiple of nothing stays nothing
                if (change.multiply() || slot != ownSlot(stat, stack)) continue;
            }
            double shown = sum + stat.shownBase;
            double amount = clamp(stat, change.apply(shown)) - stat.shownBase;
            if (own != null && Math.abs(amount - sum) < 1.0e-9) continue;
            if (own != null) for (AttributeModifier m : own) event.removeModifier(attribute, m);
            UUID id = first != null ? first.getId() : freshId(stat, slot);
            String name = first != null ? first.getName() : "Camafy item stats";
            event.addModifier(attribute, new AttributeModifier(id, name, amount, AttributeModifier.Operation.ADDITION));
        }
    }

    private static double clamp(ItemStat stat, double value) {
        return Math.max(stat.min, Math.min(stat.max, value));
    }

    /** The slot an item gives a stat in when it has none of its own: the main hand for a weapon's, else where it is worn. */
    private static EquipmentSlot ownSlot(ItemStat stat, ItemStack stack) {
        return stat.mainHand ? EquipmentSlot.MAINHAND : LivingEntity.getEquipmentSlotForItem(stack);
    }

    private static UUID freshId(ItemStat stat, EquipmentSlot slot) {
        if (stat == ItemStat.ATTACK_DAMAGE) return BaseIds.damage();
        if (stat == ItemStat.ATTACK_SPEED) return BaseIds.speed();
        return UUID.nameUUIDFromBytes(("camafy:itemstats:" + stat.id + ":" + slot.getName()).getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------ durability

    /** {@code ItemStack.getMaxDamage}: {@code own} is the item's answer for the stack. */
    public static int maxDamage(ItemStack stack, int own) {
        ItemStatRules rules = ItemStats.rules();
        if (own <= 0 || !rules.has(ItemStat.DURABILITY)) return own;
        Change change = rules.resolve(stack.getItem()).get(ItemStat.DURABILITY);
        return change == null ? own : tunedMaxDamage(stack, own, change);
    }

    @SuppressWarnings("deprecation")
    private static int tunedMaxDamage(ItemStack stack, int own, Change change) {
        if (change.multiply()) return (int) Math.max(1, Math.min(Integer.MAX_VALUE, Math.round(own * change.value())));
        // a set value is the item's base: what the stack makes of its item's own number (a quality) scales it too
        int base = stack.getItem().getMaxDamage();
        double factor = base > 0 ? (double) own / base : 1;
        return (int) Math.max(1, Math.min(Integer.MAX_VALUE, Math.round(change.value() * factor)));
    }

    /**
     * {@code ItemStack.getDamageValue}: the wear of an item whose durability a rule changed never reads as the whole of
     * it, so an item used more often than its lowered durability allows has one use left instead of breaking by the change.
     */
    public static int damageValue(ItemStack stack, int own) {
        ItemStatRules rules = ItemStats.rules();
        if (own <= 0 || !rules.has(ItemStat.DURABILITY)) return own;
        Item item = stack.getItem();
        Change change = rules.resolve(item).get(ItemStat.DURABILITY);
        if (change == null) return own;
        int ownMax = item.getMaxDamage(stack);
        if (ownMax <= 0) return own;
        int max = tunedMaxDamage(stack, ownMax, change);
        return own >= max ? Math.max(0, max - 1) : own;
    }

    // ------------------------------------------------------------------ mining

    /**
     * Forge's {@code PlayerEvent.BreakSpeed} (both sides, while a player digs): the speed scaled by the tuned speed over
     * the item's own, for a block the main-hand item is the tool for (it digs it faster than a bare hand), so
     * enchantments, effects and other mods' changes stay on top.
     */
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        ItemStatRules rules = ItemStats.rules();
        if (!rules.has(ItemStat.MINING_SPEED)) return;
        ItemStack tool = event.getEntity().getMainHandItem();
        if (tool.isEmpty()) return;
        Change change = rules.resolve(tool.getItem()).get(ItemStat.MINING_SPEED);
        if (change == null) return;
        float own = tool.getDestroySpeed(event.getState());
        if (own <= 1.0F) return;
        double tuned = Math.max(ItemStat.MINING_SPEED.min, Math.min(ItemStat.MINING_SPEED.max, change.apply(own)));
        event.setNewSpeed((float) (event.getNewSpeed() * (tuned / own)));
    }

    /**
     * Forge's {@code PlayerEvent.HarvestCheck} (both sides, when a block that needs the right tool is broken): for a
     * block the main-hand item is the tool for, whether the tuned tier may harvest it, by Forge's tier order.
     */
    public static void onHarvestCheck(PlayerEvent.HarvestCheck event) {
        ItemStatRules rules = ItemStats.rules();
        if (!rules.has(ItemStat.MINING_LEVEL)) return;
        BlockState state = event.getTargetBlock();
        if (!state.requiresCorrectToolForDrops()) return;
        ItemStack tool = event.getEntity().getMainHandItem();
        if (tool.isEmpty()) return;
        Change change = rules.resolve(tool.getItem()).get(ItemStat.MINING_LEVEL);
        if (change == null) return;
        if (tool.getItem().getDestroySpeed(tool, state) <= 1.0F) return;
        event.setCanHarvest(TierSortingRegistry.isCorrectTierForDrops(tier((int) change.value()), state));
    }

    public static Tier tier(int level) {
        return switch (Math.max(0, Math.min(4, level))) {
            case 0 -> Tiers.WOOD;
            case 1 -> Tiers.STONE;
            case 2 -> Tiers.IRON;
            case 3 -> Tiers.DIAMOND;
            default -> Tiers.NETHERITE;
        };
    }

    // ------------------------------------------------------------------ enchantability

    /** {@code ItemStack.getEnchantmentValue}: {@code own} is the item's answer for the stack; an item that can't be enchanted stays so. */
    @SuppressWarnings("deprecation")
    public static int enchantability(ItemStack stack, int own) {
        ItemStatRules rules = ItemStats.rules();
        if (own <= 0 || !rules.has(ItemStat.ENCHANTABILITY)) return own;
        Change change = rules.resolve(stack.getItem()).get(ItemStat.ENCHANTABILITY);
        if (change == null) return own;
        if (change.multiply()) return (int) Math.max(1, Math.round(own * change.value()));
        int base = stack.getItem().getEnchantmentValue();
        double factor = base > 0 ? (double) own / base : 1;
        return (int) Math.max(0, Math.round(change.value() * factor));
    }
}
