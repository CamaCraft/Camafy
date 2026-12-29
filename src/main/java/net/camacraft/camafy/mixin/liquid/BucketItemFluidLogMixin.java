package net.camacraft.camafy.mixin.liquid;

import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Buckets and fluid-logging: a bucket of a loggable liquid (a liquid mod's {@code BucketItem}) fills an
 * empty waterloggable block as a water bucket does, and an empty bucket takes a logged liquid back out
 * as that liquid's bucket. {@code emptyContents} with a container and {@code canBlockContainFluid} are
 * Forge's own methods (not obfuscated). Plain Mixin, no MixinExtras.
 *
 * <p>Scooping is an injection before {@code pickupBlock} in {@code use} since 0.1.86, not a redirect of it: Mixin allows
 * one redirect per call, Camafy's was applied first, and another mod's redirect of the same call was skipped (The Sift's
 * ichor pickup from waterlogged blocks). The injection answers only where the block holds a logged liquid and leaves
 * the call, and whoever redirects it, alone everywhere else.
 *
 * <p>Applied before other mods' mixins (priority 900), and its redirects give way: a mod that replaces
 * {@code canBlockContainFluid} or redirects the same calls (Fluidlogged) keeps its own rules there.
 */
@Mixin(value = BucketItem.class, priority = 900)
public abstract class BucketItemFluidLogMixin extends Item {
    private BucketItemFluidLogMixin(Properties properties) {
        super(properties);
    }

    @Redirect(method = {
            "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z",
            "canBlockContainFluid"
    }, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;canPlaceLiquid(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/Fluid;)Z"), require = 0)
    private boolean camafy$canFill(LiquidBlockContainer container, BlockGetter level, BlockPos pos, BlockState state, Fluid fluid) {
        Boolean answer = FluidLogging.canPlaceHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.canPlaceLiquid(level, pos, state, fluid);
    }

    @Redirect(method = "emptyContents(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/LiquidBlockContainer;placeLiquid(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)Z"), require = 0)
    private boolean camafy$fill(LiquidBlockContainer container, LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        Boolean answer = FluidLogging.placeHook(container, level, pos, state, fluid);
        return answer != null ? answer : container.placeLiquid(level, pos, state, fluid);
    }

    /**
     * Before an empty bucket asks the block it was used on: a logged liquid comes out as its own bucket, with the rest of
     * what {@code use} does after a pickup (the stat, the sound, the game event, the filled stack, the advancement). The
     * block is the one {@code use} found: the same ray from the same player in the same call.
     */
    @Inject(method = "use", cancellable = true, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/BucketPickup;pickupBlock(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/item/ItemStack;"))
    private void camafy$scoop(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        BlockHitResult hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BucketPickup pickup)) return;
        ItemStack filled = FluidLogging.pickupHook(pickup, level, pos, state);
        if (filled == null) return; // no logged liquid here: the block's own pickup, and any mod's hook on it
        ItemStack held = player.getItemInHand(hand);
        if (filled.isEmpty()) {
            cir.setReturnValue(InteractionResultHolder.fail(held));
            return;
        }
        player.awardStat(Stats.ITEM_USED.get(this));
        pickup.getPickupSound(state).ifPresent(sound -> player.playSound(sound, 1.0F, 1.0F));
        level.gameEvent(player, GameEvent.FLUID_PICKUP, pos);
        ItemStack result = ItemUtils.createFilledResult(held, player, filled);
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) CriteriaTriggers.FILLED_BUCKET.trigger(serverPlayer, filled);
        cir.setReturnValue(InteractionResultHolder.sidedSuccess(result, level.isClientSide()));
    }
}
