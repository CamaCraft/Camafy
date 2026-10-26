package net.camacraft.camafy.compat.space;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;

/**
 * Space suits, for every mod: what a body wears against vacuum, cold and a star's heat. A suit is armour in
 * {@code #camafy:space_suits} (Ad Astra's space, netherite space and jet suits, VS Genesis' space set; a pack adds its
 * own there); a body is sealed when all four pieces are suit pieces. Full Stop's vacuum suffocation and freezing stand
 * down for a sealed body; Camafy's star heat counts each piece.
 *
 * @since 0.1.50
 */
public final class SpaceSuits {
    public static final TagKey<Item> SPACE_SUITS = TagKey.create(Registries.ITEM, Camafy.id("space_suits"));
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    private SpaceSuits() {
    }

    /** How many suit pieces {@code body} wears (0 to 4). */
    public static int pieces(LivingEntity body) {
        int n = 0;
        for (EquipmentSlot slot : ARMOR) if (body.getItemBySlot(slot).is(SPACE_SUITS)) n++;
        return n;
    }

    /** Whether {@code body} wears a whole suit: sealed against vacuum and cold. */
    public static boolean sealed(LivingEntity body) {
        return pieces(body) == ARMOR.length;
    }
}
