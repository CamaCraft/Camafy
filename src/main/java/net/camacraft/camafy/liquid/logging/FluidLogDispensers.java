package net.camacraft.camafy.liquid.logging;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.mixin.liquid.DispenserBlockAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * An empty bucket in a dispenser takes a logged liquid out of a waterloggable block as that liquid's bucket, as a
 * player's bucket does ({@code BucketItemFluidLogMixin}). Vanilla's dispenser asks the block's {@code pickupBlock},
 * which knows only water: a slab holding gasoline gave a water bucket and lost the gasoline (found 2026-10-10 with
 * Flow Fun's dispensers). The bucket's existing behaviour (vanilla's, or whatever a mod put there before common setup)
 * is wrapped and still handles everything else. Part of fluid-logging ({@code liquids.fluidLogging}).
 */
public final class FluidLogDispensers {
    private FluidLogDispensers() {}

    static void init() {
        FMLJavaModLoadingContext.get().getModEventBus().addListener((FMLCommonSetupEvent event) -> event.enqueueWork(FluidLogDispensers::wrapBucket));
    }

    private static void wrapBucket() {
        DispenseItemBehavior old = DispenserBlockAccessor.camafy$registry().get(Items.BUCKET);
        if (old == null) return;
        DispenserBlock.registerBehavior(Items.BUCKET, new DefaultDispenseItemBehavior() {
            private final DefaultDispenseItemBehavior drop = new DefaultDispenseItemBehavior();

            @Override
            public ItemStack execute(BlockSource source, ItemStack stack) {
                Level level = source.getLevel();
                BlockPos pos = source.getPos().relative(source.getBlockState().getValue(DispenserBlock.FACING));
                BlockState state = level.getBlockState(pos);
                ItemStack filled = CamafyConfig.fluidLogging() ? FluidLogging.pickupHook(state.getBlock(), level, pos, state) : null;
                if (filled == null) return old.dispense(source, stack);
                if (filled.isEmpty()) return drop.dispense(source, stack);
                level.gameEvent(null, GameEvent.FLUID_PICKUP, pos);
                stack.shrink(1);
                if (stack.isEmpty()) return filled;
                if (!(source.getEntity() instanceof DispenserBlockEntity dispenser) || dispenser.addItem(filled) < 0) drop.dispense(source, filled);
                return stack;
            }
        });
    }
}
