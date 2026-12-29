package net.camacraft.camafy.mixin.fallingtrees;

import net.camacraft.camafy.compat.fallingtrees.FallingTreeDamage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Who felled a tree that is falling now ({@link FallingTreeDamage}). */
@Pseudo
@Mixin(targets = "dev.pandasystems.fallingtrees.tree.TreeFeller", remap = false)
public abstract class TreeFellerNameMixin {
    @Inject(method = "fellScannedTree", at = @At("RETURN"), remap = false)
    private void camafy$felledBy(ServerLevel level, @Nullable Player player, BlockPos origin, List<BlockPos> logs, List<BlockPos> leaves,
                                 List<BlockPos> decorations, ItemStack tool, @Coerce Object config, @Coerce Object kind, @Nullable Vec3 way,
                                 CallbackInfoReturnable<Object> cir) {
        FallingTreeDamage.felled(cir.getReturnValue(), player);
    }
}
