package net.camacraft.camafy.mixin.throwingdisc;

import net.camacraft.camafy.compat.throwingdisc.ThrowingDiscs;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A thrown disc of a material the pack made hits for that material's damage (0.1.139, patch
 * {@code throwing_disc_materials}, {@link ThrowingDiscs#thrownDamage}): the disc mod's hit stores its tier's damage
 * plus the enchantments' bonus in one float, the only float the method stores, and this hands back the material's
 * damage plus the same bonus. A disc without a material keeps the disc mod's number. Plain Mixin, by name
 * ({@code @Pseudo}), the disc mod 1.0.x only ({@code CamafyMixinPlugin}); {@code onHitEntity} is an override of the
 * game's, named as it is in a built game.
 */
@Pseudo
@Mixin(targets = "dev.lloy9d.throwingdisc.entity.ThrownDiscEntity", remap = false)
public abstract class ThrownDiscEntityMixin {

    // Projectile.onHitEntity
    @ModifyVariable(method = "m_5790_(Lnet/minecraft/world/phys/EntityHitResult;)V", at = @At("STORE"), ordinal = 0,
            remap = false, require = 0)
    private float camafy$materialDamage(float damage) {
        if (!ThrowingDiscs.any()) return damage;
        return ThrowingDiscs.thrownDamage(((ThrowableItemProjectile) (Object) this).getItem(), damage);
    }
}
