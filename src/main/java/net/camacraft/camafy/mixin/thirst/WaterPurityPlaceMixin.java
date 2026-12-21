package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.thirst.purity.WaterPurityByPlace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code water_purity_by_place} (0.1.154): Thirst Was Taken 1.4 decides what purity a block of the world's water
 * has in {@code WaterPurity.getBlockPurity(Level, BlockPos)}, which its hand drinking, bottles, bowls, buckets,
 * dispensers, canteens and Create pipes all ask. Each answer goes through {@link WaterPurityByPlace#adjust}, where
 * the rules of {@code config/camafy-waterpurity.json} decide by dimension, biome and height; water cauldrons and
 * anything that is not water keep the mod's answer. Plain Mixin, by name ({@code @Pseudo}, {@code require = 0}: a
 * release without the method leaves the mod as it is); applied with Thirst Was Taken only ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "dev.ghen.thirst.content.purity.WaterPurity", remap = false)
public abstract class WaterPurityPlaceMixin {

    @Inject(method = "getBlockPurity(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)I", at = @At("RETURN"), cancellable = true,
            remap = false, require = 0)
    private static void camafy$purityByPlace(Level level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int mod = cir.getReturnValueI();
        int here = WaterPurityByPlace.adjust(level, pos, mod);
        if (here != mod) cir.setReturnValue(here);
    }
}
