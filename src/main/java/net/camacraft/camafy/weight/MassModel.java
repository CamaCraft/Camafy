package net.camacraft.camafy.weight;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The calculation behind {@link Weights}, uncached. Ported from WeightRS's
 * {@code EntityWeightCalculator}, {@code InventoryWeightCalculator} and {@code ItemWeightCalculator}.
 */
final class MassModel {
    private MassModel() {}

    static final List<EntityWeightProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private static final EquipmentSlot[] EQUIPMENT = EquipmentSlot.values();

    // ------------------------------------------------------------------
    // Entities
    // ------------------------------------------------------------------

    static EntityMass compute(Entity entity) {
        WeightConfig.Settings s = WeightConfig.settings();

        for (EntityWeightProvider provider : PROVIDERS) {
            Double provided = ask(provider, entity);
            if (provided != null && !provided.isNaN()) {
                double kg = cap(provided, s);
                return new EntityMass(kg, 0.0, kg, EntityMass.Basis.PROVIDER);
            }
        }

        WeightConfig.EntityRule rule = s.entityRule(entity.getType());
        if (rule.blacklisted()) return EntityMass.BLACKLISTED;

        if (entity instanceof ItemEntity item) {
            double kg = cap(stackMassKg(item.getItem(), s) * s.globalMultiplier, s);
            return new EntityMass(kg, 0.0, kg, EntityMass.Basis.ITEM_STACK);
        }

        double volume = hitboxVolumeM3(entity);
        double base;
        EntityMass.Basis basis;
        if (!Double.isNaN(rule.overrideKg())) {
            base = rule.overrideKg();
            if (s.scaleOverridesBySize) base *= sizeFactor(entity, volume, s);
            basis = EntityMass.Basis.OVERRIDE;
        } else {
            base = volume * rule.densityKgM3();
            basis = EntityMass.Basis.VOLUME;
        }

        double body = cap(base * rule.multiplier() * s.globalMultiplier, s);
        // The share of the load that counts, then the cap on it (the cap is on what counts). What a resized body
        // carries is resized with it (Pehkui shrinks the items a shrunk player holds): a player shrunk to 1/16 with a full
        // inventory weighed its whole load, up to the cap - two tonnes - and landing on a ship hit it like a car.
        double load = carriedKg(entity, s) * s.carriedWeightFraction;
        if (s.scaleOverridesBySize) load *= sizeFactor(entity, volume, s);
        double carried = Math.min(load, s.maxInventoryWeightKg) * s.globalMultiplier;
        return new EntityMass(body, carried, cap(body + carried, s), basis);
    }

    private static Double ask(EntityWeightProvider provider, Entity entity) {
        try {
            return provider.getWeightKg(entity);
        } catch (RuntimeException e) {
            LogOnce.error(Camafy.LOGGER, "camafy-weight-provider:" + provider.getClass().getName(),
                    "Weight provider {} threw and is skipped: {}", provider.getClass().getName(), e.toString());
            return null;
        }
    }

    private static double cap(double kg, WeightConfig.Settings s) {
        return Math.max(0.0, Math.min(kg, s.maxEntityWeightKg));
    }

    /**
     * The hitbox volume in m³ (one block = one metre), measured in the STANDING pose. WeightRS and
     * Full Stop both used the live bounding box, which made a crouching player 17% lighter and a
     * swimming or gliding one 67% lighter (Full Stop's ×3 for elytra flight was undoing exactly
     * that). {@code getDimensions} still follows real size: babies, slime size, phantom size, and
     * Pehkui, which scales it (and the player's, armour stand's and camel's overrides) at return.
     * Forge's {@code EntityEvent.Size} can resize an entity beyond what {@code getDimensions}
     * reports, so the ratio between its actual box and its natural box for the current pose is
     * carried across.
     */
    static double hitboxVolumeM3(Entity entity) {
        double volume = volume(entity.getDimensions(Pose.STANDING));
        double natural = volume(entity.getDimensions(entity.getPose()));
        double actual = (double) entity.getBbWidth() * entity.getBbWidth() * entity.getBbHeight();
        if (natural > 0.0 && actual > 0.0 && Double.isFinite(actual / natural)) volume *= actual / natural;
        if (!(volume > 0.0) || !Double.isFinite(volume)) {
            // Modded entities that set their box by hand and report no dimensions.
            AABB box = entity.getBoundingBox();
            volume = box.getXsize() * box.getYsize() * box.getZsize();
        }
        return Double.isFinite(volume) && volume > 0.0 ? volume : 0.0;
    }

    /**
     * The entity's volume relative to its type's normal size, so an absolute weight follows size by
     * the cube law: a calf (half size) is 0.125 of a cow, a player shrunk to 1/16 by Pehkui 1/4096
     * of a player, one grown to 2 eight players. {@link #hitboxVolumeM3} already sees every resize
     * (Pehkui scales {@code getDimensions}), so no size mod's API is needed. Clamped to
     * {@code minSizeFactor} .. {@code maxSizeFactor}.
     */
    static double sizeFactor(Entity entity, double volume, WeightConfig.Settings s) {
        double normal = volume(entity.getType().getDimensions());
        if (!(normal > 0.0)) return 1.0;
        double factor = volume / normal;
        if (!Double.isFinite(factor)) return 1.0;
        return Math.max(s.minSizeFactor, Math.min(factor, s.maxSizeFactor));
    }

    private static double volume(EntityDimensions dimensions) {
        return (double) dimensions.width * dimensions.width * dimensions.height;
    }

    /**
     * What the entity carries. Only known, bounded inventories are scanned (player inventory,
     * equipment, {@link InventoryCarrier} mobs, container vehicles), never generic item-handler
     * capabilities: that keeps it cheap and avoids counting equipment twice through capability
     * wrappers.
     */
    private static double carriedKg(Entity entity, WeightConfig.Settings s) {
        if (!s.inventoryWeight || !s.itemWeightsEnabled) return 0.0;
        double total = 0.0;
        if (entity instanceof Player player) {
            // Main inventory, hotbar, armour and offhand: no separate equipment pass needed.
            Inventory inventory = player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) total += stackMassKg(inventory.getItem(i), s);
        } else if (entity instanceof LivingEntity living) {
            if (s.includeEquipment) {
                for (EquipmentSlot slot : EQUIPMENT) total += stackMassKg(living.getItemBySlot(slot), s);
            }
            if (living instanceof InventoryCarrier carrier) {
                SimpleContainer inventory = carrier.getInventory();
                for (int i = 0; i < inventory.getContainerSize(); i++) total += stackMassKg(inventory.getItem(i), s);
            }
        }
        if (s.includeContainerEntities && entity instanceof ContainerEntity container) {
            // getItemStacks, not getItem: getItem rolls a pending loot table just by looking.
            for (ItemStack stack : container.getItemStacks()) total += stackMassKg(stack, s);
        }
        return total;
    }

    // ------------------------------------------------------------------
    // Items
    // ------------------------------------------------------------------

    /** One item of the stack: config override > block mass (for block items) > default. */
    static double itemMassKg(ItemStack stack, WeightConfig.Settings s) {
        if (stack.isEmpty() || !s.itemWeightsEnabled) return 0.0;
        Item item = stack.getItem();
        double override = s.itemOverride(item);
        if (!Double.isNaN(override)) return override;
        if (s.useBlockMass && item instanceof BlockItem blockItem) {
            // The same table the ship mass ledger uses, so an item weighs what its block adds to a ship.
            OptionalDouble mass = WeightSources.blockMassKg(blockItem.getBlock().defaultBlockState());
            if (mass.isPresent() && Double.isFinite(mass.getAsDouble())) {
                return Math.max(0.0, mass.getAsDouble()) * s.itemBlockMassMultiplier;
            }
        }
        return s.defaultItemWeightKg;
    }

    static double stackMassKg(ItemStack stack, WeightConfig.Settings s) {
        return stack.isEmpty() ? 0.0 : itemMassKg(stack, s) * stack.getCount();
    }
}
