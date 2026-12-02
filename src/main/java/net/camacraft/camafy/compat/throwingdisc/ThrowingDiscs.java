package net.camacraft.camafy.compat.throwingdisc;

import com.google.common.collect.ImmutableMultimap;
import com.google.common.collect.Multimap;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lloyd's Throwing Disc in the pack's other materials (0.1.139, patch {@code throwing_disc_materials}).
 *
 * <p>The disc mod's five discs (copper, iron, gold, diamond, netherite) take every number from an enum of tiers
 * ({@code DiscTier}): the hit's damage, the speed, the bounces, the flight's length, the enchantability and the repair
 * item. An enum can't take a sixth entry from a script, so the pack's startup script
 * ({@code kubejs/startup_scripts/discs_items.js}, written by {@code TESTING/tools/weaponry/generate.py}) makes each
 * further disc as the disc mod's own item on the disc tier nearest its material, for the disc's feel (speed, bounces,
 * flight), and then calls {@link #define} with what the material sets: the damage, the enchantability and the repair
 * tag. Once, when the disc is made: the disc's melee modifiers (the disc mod's own two, with the material's damage) and
 * its tool tier (repaired by the material's tag, which is also where Quality Finds! reads a tool's material) are put on
 * the item. The two hooks the disc mod keeps answering from its enum are its enchantability and its repair check
 * ({@code mixin.throwingdisc.ThrowingDiscItemMixin}), and the damage of a thrown disc's hit, which it works out from
 * its tier on each hit ({@code mixin.throwingdisc.ThrownDiscEntityMixin}: the material's damage in place of the
 * tier's, the enchantments' bonus kept). A disc nobody defined (the disc mod's own five) is untouched.
 *
 * <p>Switch: the patch ({@code [patches]} in camafy-common.toml), or {@code -Dcamafy.throwingDiscMaterials=false}; with
 * either off the further discs fight, repair and enchant as their base tier. Only with the disc mod 1.0.x (gated in
 * {@code CamafyMixinPlugin}). No per-tick cost: one map lookup per hit, per enchanting and per anvil check.
 */
public final class ThrowingDiscs {
    public static final String PATCH = "throwing_disc_materials";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final String DISC_ITEM = "dev.lloy9d.throwingdisc.item.ThrowingDiscItem";
    /** The melee modifiers' ids: vanilla's own (Item.BASE_ATTACK_DAMAGE_UUID and BASE_ATTACK_SPEED_UUID), as the disc mod uses. */
    private static final UUID ATTACK_DAMAGE = UUID.fromString("CB3F55D3-645C-4F38-A497-9C13A33DB5CF");
    private static final UUID ATTACK_SPEED = UUID.fromString("FA233E1C-4180-4865-B01B-BCCE9785ACA3");
    /** The disc mod's attack speed modifier (-2.2, a disc swings as fast as its own discs). */
    private static final double SWING = -2.2;

    private static final Map<Item, Material> MATERIALS = new ConcurrentHashMap<>();

    /**
     * A defined disc's material. {@code baseDamage} is its disc tier's damage, which the disc mod adds into every hit
     * and which {@link #thrownDamage} takes back out.
     */
    public record Material(float damage, int enchantability, TagKey<Item> repair, float baseDamage) {
    }

    private ThrowingDiscs() {
    }

    /**
     * Gives a disc the material's numbers. Called by the pack's startup script right after it makes the disc item,
     * before the item is registered; {@code repairTag} is an item tag ({@code kubejs:weaponry/stratus}, with or
     * without a {@code #}). Returns whether the disc took them (false with the patch off, or for an item that isn't
     * one of the disc mod's).
     */
    public static boolean define(Item item, float damage, int enchantability, String repairTag) {
        if (item == null || !Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.throwingDiscMaterials"))) return false;
        if (!DISC_ITEM.equals(item.getClass().getName())) {
            LOGGER.warn("[Camafy] throwing discs: {} is not a disc of Lloyd's Throwing Disc; its numbers are left alone", item.getClass().getName());
            return false;
        }
        try {
            float baseDamage = baseDamage(item);
            ResourceLocation tagId = ResourceLocation.tryParse(repairTag.startsWith("#") ? repairTag.substring(1) : repairTag);
            if (tagId == null) throw new IllegalArgumentException("not a tag: " + repairTag);
            TagKey<Item> repair = ItemTags.create(tagId);
            Material material = new Material(damage, enchantability, repair, baseDamage);
            // the melee numbers: the disc mod's own two modifiers, with the material's damage
            ImmutableMultimap.Builder<Attribute, AttributeModifier> modifiers = ImmutableMultimap.builder();
            modifiers.put(Attributes.ATTACK_DAMAGE, new AttributeModifier(ATTACK_DAMAGE, "Weapon modifier", damage - 1.0, AttributeModifier.Operation.ADDITION));
            modifiers.put(Attributes.ATTACK_SPEED, new AttributeModifier(ATTACK_SPEED, "Weapon modifier", SWING, AttributeModifier.Operation.ADDITION));
            Field field = item.getClass().getDeclaredField("defaultModifiers");
            field.setAccessible(true);
            field.set(item, modifiers.build());
            // the tool tier the game and other mods read: repaired by the material's tag (Quality Finds! takes the
            // material from it), the material's enchantability and damage
            ObfuscationReflectionHelper.setPrivateValue(TieredItem.class, (TieredItem) item,
                    new MaterialTier(item.getMaxDamage(), damage - 1.0F, enchantability, repair), "f_43306_");
            MATERIALS.put(item, material);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.error("[Camafy] throwing discs: a disc's material could not be set ({}); it fights as its base tier", e.toString());
            return false;
        }
    }

    /** The material of a disc {@link #define} took, or null. */
    @Nullable
    public static Material of(Item item) {
        return MATERIALS.isEmpty() ? null : MATERIALS.get(item);
    }

    /** Whether any disc was given a material (the pack's further discs are there and the patch is on). */
    public static boolean any() {
        return !MATERIALS.isEmpty();
    }

    /**
     * The damage a thrown disc's hit deals: the disc mod works it out as its tier's damage plus the enchantments'
     * bonus; a defined disc deals its material's damage plus the same bonus.
     */
    public static float thrownDamage(ItemStack stack, float computed) {
        Material material = stack == null ? null : of(stack.getItem());
        return material == null ? computed : computed - material.baseDamage() + material.damage();
    }

    private static float baseDamage(Item item) throws ReflectiveOperationException {
        Object tier = item.getClass().getMethod("tier").invoke(item);
        return ((Number) tier.getClass().getMethod("damage").invoke(tier)).floatValue();
    }

    /** A defined disc's tool tier: its durability, damage and enchantability, repaired by its material's tag. */
    private static final class MaterialTier implements Tier {
        private final int uses;
        private final float damageBonus;
        private final int enchantability;
        private final TagKey<Item> repair;
        private volatile Ingredient ingredient;

        MaterialTier(int uses, float damageBonus, int enchantability, TagKey<Item> repair) {
            this.uses = uses;
            this.damageBonus = damageBonus;
            this.enchantability = enchantability;
            this.repair = repair;
        }

        @Override
        public int getUses() {
            return uses;
        }

        @Override
        public float getSpeed() {
            return 1.0F;
        }

        @Override
        public float getAttackDamageBonus() {
            return damageBonus;
        }

        @Override
        public int getLevel() {
            return 0;
        }

        @Override
        public int getEnchantmentValue() {
            return enchantability;
        }

        @Override
        public Ingredient getRepairIngredient() {
            // made once, as vanilla's tiers make theirs (the game renews what a tag ingredient holds when tags reload)
            Ingredient i = ingredient;
            if (i == null) ingredient = i = Ingredient.of(repair);
            return i;
        }
    }
}
