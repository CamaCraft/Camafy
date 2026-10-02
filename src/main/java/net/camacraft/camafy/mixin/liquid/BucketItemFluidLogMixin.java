package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Buckets and fluid-logging: a bucket of a loggable liquid (a liquid mod's {@code BucketItem}) fills an
 * empty waterloggable block as a water bucket does, and an empty bucket takes a logged liquid back out
 * as that liquid's bucket. {@code emptyContents} with a container and {@code canBlockContainFluid} are
 * Forge's own methods (not obfuscated). Plain Mixin, no MixinExtras.
 */
@Mixin(BucketItem.class)
public abstract class BucketItemFluidLogMixin {
    @Redirect(method = {
            "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z",
            "canBlockContainFluid"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;canPlaceLiquid(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/Fluid;)Z"))
    private boolean camafy$canFill(LiquidBlockContainer container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        Boolean answer = FluidLogging.canPlaceHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.canPlaceLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;placeLiquid(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)Z"))
    private boolean camafy$fill(LiquidBlockContainer container, LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        Boolean answer = FluidLogging.placeHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.placeLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack camafy$scoop(BucketPickup pickup, LevelAccessor level, BlockPos pos, BlockState state) {
        ItemStack answer = FluidLogging.pickupHook(pickup, level, pos, state);
        return answer != null ? answer : pickup.pickupBlock(level, pos, state);
    }
}
