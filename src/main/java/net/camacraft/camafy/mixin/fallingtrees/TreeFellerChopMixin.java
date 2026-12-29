package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.TreeHandOver;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Breaking or digging a log TreeChop chops fells no tree, and a tree chopped through falls whole ({@link TreeHandOver}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.TreeFeller", remap = false)
public abstract class TreeFellerChopMixin {
    @Inject(method = "canPlayerTriggerFell", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$notWhatIsChopped(Player player, @Coerce Object config, @Nullable BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (TreeHandOver.handing()) cir.setReturnValue(true);
        else if (pos != null && TreeHandOver.isTreeChops(player.level(), pos)) cir.setReturnValue(false);
    }

    @Inject(method = "computeMaxFellableTrunks", at = @At("HEAD"), cancellable = true, remap = false)
    private void camafy$wholeWhateverTheAxe(ItemStack tool, int logs, Player player, @Coerce Object config, CallbackInfoReturnable<Integer> cir) {
        if (TreeHandOver.handing()) cir.setReturnValue(logs);
    }

    @ModifyArg(method = "fellScannedTree", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/world/item/ItemStack;m_41622_(ILnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V"))
    private int camafy$theAxeKeepsItsLastUse(int uses) {
        return TreeHandOver.wear(uses);
    }
}
