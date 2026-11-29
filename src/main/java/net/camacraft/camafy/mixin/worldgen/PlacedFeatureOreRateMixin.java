package net.camacraft.camafy.mixin.worldgen;

import net.camacraft.camafy.world.oregen.OreRates;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code ore_rates}: opens the scope of the placed feature being made (its rate, from its id or its ore blocks)
 * for {@link ConfiguredFeatureOreRateMixin}, which judges each vein, and closes it. Plain injections at the head and
 * the returns, nothing redirected.
 */
@Mixin(PlacedFeature.class)
public abstract class PlacedFeatureOreRateMixin {
    @Inject(method = "placeWithContext(Lnet/minecraft/world/level/levelgen/placement/PlacementContext;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"))
    private void camafy$openOreScope(PlacementContext context, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        double factor = 1.0;
        long hash = 0L;
        if (OreRates.active()) {
            PlacedFeature self = (PlacedFeature) (Object) this;
            ResourceLocation id = context.getLevel().registryAccess().registryOrThrow(Registries.PLACED_FEATURE).getKey(self);
            if (id != null) {
                factor = OreRates.factor(id, self.feature().value().config());
                hash = OreRates.mix(id.toString().hashCode());
            }
        }
        OreRates.push(new OreRates.Scope(factor, hash));
    }

    @Inject(method = "placeWithContext(Lnet/minecraft/world/level/levelgen/placement/PlacementContext;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("RETURN"))
    private void camafy$closeOreScope(PlacementContext context, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        OreRates.pop();
    }
}
