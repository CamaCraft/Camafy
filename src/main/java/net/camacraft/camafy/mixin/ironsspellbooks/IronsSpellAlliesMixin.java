package net.camacraft.camafy.mixin.ironsspellbooks;

import net.camacraft.camafy.compat.ironsspellbooks.IronsSpellAllies;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Iron's Spells' friendly-fire question ({@code DamageSources.isFriendlyFireBetween}) answered from the match hosts
 * while one has a say about both bodies ({@link IronsSpellAllies#spares}); Iron's own answer otherwise. Plain Mixin,
 * by name ({@code @Pseudo}: Camafy neither needs Iron's to compile nor to be installed), optional, and applied only
 * with Iron's 1.20.1-3.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.damage.DamageSources", remap = false)
public abstract class IronsSpellAlliesMixin {

    @Inject(method = "isFriendlyFireBetween", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$hostsSides(Entity attacker, Entity target, CallbackInfoReturnable<Boolean> cir) {
        Boolean spares = IronsSpellAllies.spares(attacker, target);
        if (spares != null) cir.setReturnValue(spares);
    }
}
