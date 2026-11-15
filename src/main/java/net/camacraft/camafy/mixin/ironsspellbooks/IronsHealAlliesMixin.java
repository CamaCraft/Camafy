package net.camacraft.camafy.mixin.ironsspellbooks;

import net.camacraft.camafy.compat.ironsspellbooks.IronsSpellAllies;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Iron's Spells' heal question ({@code Utils.shouldHealEntity}) answered from the match hosts while one has a say
 * about both bodies ({@link IronsSpellAllies#heals}); Iron's own answer otherwise (with no scoreboard team it heals every
 * player, enemies included). Plain Mixin, by name, optional, applied only with Iron's 1.20.1-3.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.util.Utils", remap = false)
public abstract class IronsHealAlliesMixin {

    @Inject(method = "shouldHealEntity", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$hostsSides(Entity healer, Entity target, CallbackInfoReturnable<Boolean> cir) {
        Boolean heals = IronsSpellAllies.heals(healer, target);
        if (heals != null) cir.setReturnValue(heals);
    }
}
