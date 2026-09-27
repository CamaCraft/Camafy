package net.camacraft.camafy.physics;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

/**
 * Damage-type tags for "this damage came from hitting something". Full Stop replaces vanilla fall
 * and fly-into-wall damage with its own kinetic types, and other mods add their own crash types, so
 * a rule like "no fall damage in this arena" or "Long Fall Boots stop landing damage" should test
 * these tags (or vanilla's {@code #minecraft:is_fall}), never an exact damage type.
 */
public final class ImpactTags {
    /**
     * Any damage from a moving body stopping hard: falls, landings, wall and ship impacts.
     * Contains vanilla fall + fly_into_wall and (when installed) Full Stop's kinetic types,
     * WallJump's wall-cling catch.
     */
    public static final TagKey<DamageType> IS_IMPACT = TagKey.create(Registries.DAMAGE_TYPE, Camafy.id("is_impact"));

    private ImpactTags() {}

    public static boolean isImpact(DamageSource source) {
        return source.is(IS_IMPACT);
    }
}
