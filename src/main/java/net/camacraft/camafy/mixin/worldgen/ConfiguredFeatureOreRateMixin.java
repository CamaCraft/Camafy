package net.camacraft.camafy.mixin.worldgen;

import net.camacraft.camafy.world.oregen.OreRates;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code ore_rates}: each vein of a placed feature with a rate is judged by a hash of the seed, the feature and
 * the vein's position ({@link OreRates#roll}): a rate under 1 skips the vein when the roll is above it; a rate over 1
 * places the extra veins beside it (within 4 blocks, their own random from the hash). Veins made for an extra are not
 * judged again.
 */
@Mixin(ConfiguredFeature.class)
public abstract class ConfiguredFeatureOreRateMixin {
    private static final String PLACE = "place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z";

    @Inject(method = PLACE, at = @At("HEAD"), cancellable = true)
    private void camafy$thinVein(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        OreRates.Scope scope = OreRates.current();
        if (scope == null || scope.factor() >= 1.0 || OreRates.placingExtra()) return;
        if (OreRates.roll(level.getSeed(), scope.featureHash(), pos.getX(), pos.getY(), pos.getZ(), 0) >= scope.factor()) cir.setReturnValue(false);
    }

    @Inject(method = PLACE, at = @At("RETURN"))
    private void camafy$extraVeins(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        OreRates.Scope scope = OreRates.current();
        if (scope == null || scope.factor() <= 1.0 || OreRates.placingExtra()) return;
        double extra = scope.factor() - 1.0;
        int count = (int) extra;
        if (OreRates.roll(level.getSeed(), scope.featureHash(), pos.getX(), pos.getY(), pos.getZ(), 1) < extra - count) count++;
        if (count == 0) return;
        OreRates.placingExtra(true);
        try {
            ConfiguredFeature<?, ?> self = (ConfiguredFeature<?, ?>) (Object) this;
            for (int i = 0; i < count; i++) {
                long h = OreRates.mix(level.getSeed() ^ scope.featureHash() ^ pos.asLong() * 31L + i);
                int dx = (int) ((h & 0xFL) % 9) - 4, dy = (int) (((h >>> 8) & 0xFL) % 9) - 4, dz = (int) (((h >>> 16) & 0xFL) % 9) - 4;
                self.place(level, generator, RandomSource.create(h), pos.offset(dx, dy, dz));
            }
        } finally {
            OreRates.placingExtra(false);
        }
    }
}
