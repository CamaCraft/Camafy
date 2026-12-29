package net.camacraft.camafy.mixin.quark;

import net.camacraft.camafy.compat.quark.CrateContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Quark crate never tells its chunk that its items changed. A hopper in the next chunk filled it, both chunks unloaded, and
 * the crate came back as it had been: what went in was gone, what came out was there twice (patch {@code quark_crate_storage}).
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.addons.oddities.capability.CrateItemHandler", remap = false)
public abstract class CrateContentsMixin implements CrateContents {

    @Unique
    @Nullable
    private BlockEntity camafy$crate;

    @Override
    public void camafy$belongsTo(BlockEntity crate) {
        camafy$crate = crate;
    }

    @Inject(method = "onContentsChanged", at = @At("TAIL"), remap = false, require = 0)
    private void camafy$tellTheChunk(int slot, CallbackInfo ci) {
        Level level = camafy$crate == null ? null : camafy$crate.getLevel();
        if (level != null && !level.isClientSide) camafy$crate.setChanged();
    }
}
