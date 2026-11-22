package net.camacraft.camafy.mixin.client.vanillabackport;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Vanilla Backport's leaf litter takes its dry foliage colour without a tint cache of its own per block (0.1.114,
 * patch {@code vanilla_backport_dry_foliage}).
 *
 * <p>Vanilla Backport 1.2.2's {@code LeafColors.getAverageDryFoliageColor(BlockPos)}, the colour of every leaf litter
 * quad the chunk builders mesh, builds a {@code new BlockTintCache(pos -> level.calculateBlockTint(pos, resolver))}
 * for each call and asks it once. Each of those caches allocates a 1,024-slot map (about 20 KB) that is garbage at
 * once, and leaves its per-thread entry behind in the thread that asked: a {@code ThreadLocal}'s value is held by the
 * thread's own map until a later lookup happens to clear the slot, so every chunk builder kept a {@code CacheData},
 * its lock and a 256-colour layer per leaf litter block it had drawn. In the main pack after a flight over new land
 * (harness {@code harden_soak}, 2026-11-21) that was 733,000 of each, about 1 GB of the client's 6 GB live heap.
 * A fresh cache always misses, so its answer is {@code calculateBlockTint(pos, resolver)} on the same level: that is
 * what this returns, at the point where Vanilla Backport would build the cache (after its own per-biome colour),
 * with the same level it reads. No colour changes.
 *
 * <p>Plain Mixin, by name ({@code @Pseudo}), client only; {@code require = 0}, so a Vanilla Backport that no longer
 * builds a cache there simply leaves it out.
 */
@Pseudo
@Mixin(targets = "com.blackgear.vanillabackport.client.api.modules.falling_leaves.LeafColors", remap = false)
public abstract class DryFoliageTintMixin {
    @Shadow(remap = false)
    @Final
    public static ColorResolver DRY_FOLIAGE_COLOR_RESOLVER;

    @Inject(method = "getAverageDryFoliageColor(Lnet/minecraft/core/BlockPos;)I",
            at = @At(value = "NEW", target = "net/minecraft/client/color/block/BlockTintCache"),
            cancellable = true, remap = false, require = 0)
    private static void camafy$tintWithoutACache(BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        ClientLevel level = Minecraft.getInstance().level;
        ColorResolver resolver = DRY_FOLIAGE_COLOR_RESOLVER;
        if (level == null || resolver == null) return; // the world was left meanwhile: Vanilla Backport goes on with the level it read
        cir.setReturnValue(level.calculateBlockTint(pos, resolver));
    }
}
