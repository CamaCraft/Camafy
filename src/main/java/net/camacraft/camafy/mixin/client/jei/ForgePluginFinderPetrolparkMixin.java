package net.camacraft.camafy.mixin.client.jei;

import net.camacraft.camafy.compat.petrolpark.PetrolparkJei;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Hands Petrolpark's JEI plugin to JEI with the plugins JEI found itself, in place of Petrolpark's own mixin, which no longer
 * fits JEI 15.75 (patch {@code petrolpark_jei_plugin}, {@link PetrolparkJei}). Plain Mixin, by name; applied only when
 * {@link PetrolparkJei#repairs()} ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "mezz.jei.forge.startup.ForgePluginFinder", remap = false)
public abstract class ForgePluginFinderPetrolparkMixin {
    @Inject(method = "getModPlugins()Ljava/util/List;", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void camafy$petrolparkPlugin(CallbackInfoReturnable<List<?>> cir) {
        List<?> plugins = cir.getReturnValue();
        List<?> with = PetrolparkJei.withPlugin(plugins);
        if (with != plugins) cir.setReturnValue(with);
    }
}
