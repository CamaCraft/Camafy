package net.camacraft.camafy.enchant;

/**
 * Where an enchantment can come from, as {@code config/camafy-enchantments.json} names it ({@code "table"},
 * {@code "trades"}, {@code "loot"}, {@code "anvil"}). Every source is allowed unless a rule says otherwise.
 *
 * @since 0.1.109
 */
public enum EnchantSource {
    /** The enchanting table (vanilla's and Easy Magic's, which picks through the same method). */
    TABLE("table"),
    /** Villager and wandering trader offers: enchanted books and enchanted tools. */
    TRADES("trades"),
    /** Loot: chests, mob drops, fishing, archaeology, a mob's spawn equipment, anything a loot table rolls. */
    LOOT("loot"),
    /** Combining at an anvil (vanilla's and Easy Anvils'): an enchantment added to an item from the other one. */
    ANVIL("anvil");

    public final String key;

    EnchantSource(String key) {
        this.key = key;
    }
}
