package net.camacraft.camafy.itemstats;

import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * What {@link ItemStats} can change of an item (0.1.134, patch {@code item_stats}). The attribute stats are read as a
 * player reads them on the tooltip: attack damage and attack speed include the bare hand's own 1 and 4 (a diamond
 * sword's are 7 and 1.6), the others are the item's own amount.
 */
public enum ItemStat {
    /** The damage of a hit with the item in the main hand, as the tooltip says it (the bare hand's 1 included). */
    ATTACK_DAMAGE("attack_damage", () -> Attributes.ATTACK_DAMAGE, 1.0, 0, 2048, true),
    /** Attacks a second with the item in the main hand, as the tooltip says it (the bare hand's 4 included). */
    ATTACK_SPEED("attack_speed", () -> Attributes.ATTACK_SPEED, 4.0, 0.05, 1024, true),
    /** Extra knockback of a hit with the item in the main hand (each point is one level of Knockback). */
    ATTACK_KNOCKBACK("attack_knockback", () -> Attributes.ATTACK_KNOCKBACK, 0, 0, 5, true),
    /** Armour points while worn. */
    ARMOR("armor", () -> Attributes.ARMOR, 0, 0, 30, false),
    /** Armour toughness while worn. */
    ARMOR_TOUGHNESS("armor_toughness", () -> Attributes.ARMOR_TOUGHNESS, 0, 0, 20, false),
    /** Knockback resistance while worn, as the game counts it: 0.1 is a netherite piece's, 1 is no knockback at all. */
    KNOCKBACK_RESISTANCE("knockback_resistance", () -> Attributes.KNOCKBACK_RESISTANCE, 0, 0, 1, false),
    /** How many uses the item has (only for items that wear out). */
    DURABILITY("durability", null, 0, 1, 1_000_000, false),
    /** How fast the item digs the blocks it is the tool for (a diamond pickaxe's is 8). */
    MINING_SPEED("mining_speed", null, 0, 0.1, 1000, false),
    /** What the tool can harvest: 0 wood or gold, 1 stone, 2 iron, 3 diamond, 4 netherite. Set only, never multiplied. */
    MINING_LEVEL("mining_level", null, 0, 0, 4, false),
    /** How well the item enchants (a diamond tool's is 10, a golden one's 22). */
    ENCHANTABILITY("enchantability", null, 0, 0, 100, false);

    public static final ItemStat[] VALUES = values();

    public final String id;
    @Nullable
    private final Supplier<Attribute> attribute;
    /** What a bare hand has of the attribute, which the tooltip adds to the item's amount (attack damage 1, attack speed 4). */
    public final double shownBase;
    public final double min;
    public final double max;
    /** An attribute of the main hand (a weapon's); the others belong to the slot the item is worn in. */
    public final boolean mainHand;

    ItemStat(String id, @Nullable Supplier<Attribute> attribute, double shownBase, double min, double max, boolean mainHand) {
        this.id = id;
        this.attribute = attribute;
        this.shownBase = shownBase;
        this.min = min;
        this.max = max;
        this.mainHand = mainHand;
    }

    /** The attribute behind it, or null for durability, mining and enchantability. */
    @Nullable
    public Attribute attribute() {
        return attribute == null ? null : attribute.get();
    }

    public boolean isAttribute() {
        return attribute != null;
    }

    /** Whole numbers only. */
    public boolean whole() {
        return this == DURABILITY || this == MINING_LEVEL || this == ENCHANTABILITY;
    }

    public boolean canMultiply() {
        return this != MINING_LEVEL;
    }

    public double clamp(double value) {
        double v = Math.max(min, Math.min(max, value));
        return whole() ? Math.rint(v) : v;
    }

    @Nullable
    public static ItemStat byId(String id) {
        if (id == null) return null;
        String s = id.trim().toLowerCase(Locale.ROOT);
        if (s.equals("armour")) s = "armor";
        if (s.equals("armour_toughness") || s.equals("toughness")) s = "armor_toughness";
        if (s.equals("damage")) s = "attack_damage";
        for (ItemStat stat : VALUES) if (stat.id.equals(s)) return stat;
        return null;
    }
}
