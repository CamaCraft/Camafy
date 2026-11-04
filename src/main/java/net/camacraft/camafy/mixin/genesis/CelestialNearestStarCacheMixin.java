package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.NearestStarCache;
import net.minecraft.core.Registry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * VS Genesis 0.7's {@code Celestial.getNearestStar(time, partial, registry)} answered from {@link NearestStarCache}
 * when this thread has already searched for this celestial, registry and tick, and remembered after a search. Plain
 * Mixin, by name ({@code @Pseudo}: Genesis isn't needed to compile Camafy), both injections optional, applied only with
 * Genesis 0.7.x and not with {@code -Dcamafy.genesisNearestStarCache=false} ({@code CamafyMixinPlugin}). A cancelled
 * HEAD returns before the method's own returns, so a cached answer is never remembered twice.
 */
@Pseudo
@Mixin(targets = "shipwrights.genesis.space.Celestial", remap = false)
public abstract class CelestialNearestStarCacheMixin {

    @Inject(method = "getNearestStar", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$nearestStarFromTheCache(long time, float partial, Registry<?> registry, CallbackInfoReturnable<Object> cir) {
        if (!NearestStarCache.enabled()) return;
        Object star = NearestStarCache.get(this, registry, time);
        if (star != null) cir.setReturnValue(star);
    }

    @Inject(method = "getNearestStar", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$rememberTheNearestStar(long time, float partial, Registry<?> registry, CallbackInfoReturnable<Object> cir) {
        if (!NearestStarCache.enabled()) return;
        Object star = cir.getReturnValue();
        if (star != null) NearestStarCache.put(this, registry, time, star);
    }
}
