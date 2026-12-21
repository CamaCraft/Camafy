package net.camacraft.camafy.mixin.thirst;

import net.camacraft.camafy.compat.thirst.purity.SkyrootBuckets;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Patch {@code thirst_skyroot_bucket} (0.1.154): the Aether's Skyroot bucket has a {@code use} of its own, so Thirst
 * Was Taken 1.4's hook in vanilla's {@code BucketItem.use} never sees it and a Skyroot water bucket carries no purity:
 * poured into a cauldron, dirty swamp water came back out as water without any. As the mod does for vanilla's bucket,
 * the purity of the source block the player looks at is read at the head of the use and written on the filled bucket
 * where it is handed over ({@link SkyrootBuckets}). Plain Mixin, by name ({@code @Pseudo}, {@code require = 0}; the
 * names are the ones the Aether's jar has at run time); applied with Thirst Was Taken only ({@code CamafyMixinPlugin}),
 * and only where the Aether is installed.
 */
@Pseudo
@Mixin(targets = "com.aetherteam.aether.item.miscellaneous.bucket.SkyrootBucketItem", remap = false)
public abstract class SkyrootBucketPurityMixin {

    @Inject(method = {"m_7203_", "use"}, at = @At("HEAD"), remap = false, require = 0)
    private void camafy$purityOfTheWater(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        SkyrootBuckets.beforeUse(level, player);
    }

    @ModifyArg(method = {"m_7203_", "use"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemUtils;m_41813_(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;",
            remap = false), index = 2, remap = false, require = 0)
    private ItemStack camafy$stampPurity(ItemStack filled) {
        return SkyrootBuckets.stamp(filled);
    }
}
