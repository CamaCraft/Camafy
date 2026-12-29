package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.fluids.capability.wrappers.BucketPickupHandlerWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Forge's fluid handler for a block a bucket can empty drains a logged liquid as that liquid. */
@Mixin(value = BucketPickupHandlerWrapper.class, remap = false, priority = 900)
public abstract class ForgeBucketPickupWrapperFluidLogMixin {
    @Redirect(method = {
            "drain(Lnet/minecraftforge/fluids/FluidStack;Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;",
            "drain(ILnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)Lnet/minecraftforge/fluids/FluidStack;"
    }, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"), require = 0)
    private ItemStack camafy$drain(BucketPickup pickup, LevelAccessor level, BlockPos pos, BlockState state) {
        ItemStack answer = FluidLogging.pickupHook(pickup, level, pos, state);
        return answer != null ? answer : pickup.pickupBlock(level, pos, state);
    }
}
