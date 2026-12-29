package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.FallingTreeDamage;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** What a falling tree does to somebody is its feller's doing ({@link FallingTreeDamage}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.entity.TreeEntity", remap = false)
public abstract class TreeEntityDamageMixin {
    @Redirect(method = "damageEntitiesInPath", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/entity/LivingEntity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"))
    private boolean camafy$itsFellersDoing(LivingEntity hurt, DamageSource damage, float amount) {
        return hurt.hurt(FallingTreeDamage.by((Entity) (Object) this, hurt, damage), amount);
    }
}
