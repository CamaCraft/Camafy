package net.camacraft.camafy.mixin.jade;

import net.camacraft.camafy.compat.jade.JadeLockedStorage;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Jade's block providers that show an item a block holds send nothing for a block locked against the player
 * ({@link JadeLockedStorage}, patch {@code jade_locked_storage}, 0.1.134): the head of the typed
 * {@code appendServerData(CompoundTag, BlockAccessor)} of Jade 11's furnace, brewing stand, chiseled bookshelf, jukebox
 * and lectern providers (the bridge method taking an {@code Accessor} calls it). Plain Mixin, by name
 * ({@code @Pseudo}), the accessor taken as an {@code Object}; applied only with Jade 11 and Locks Reforged
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = {
        "snownee.jade.addon.vanilla.FurnaceProvider",
        "snownee.jade.addon.vanilla.BrewingStandProvider",
        "snownee.jade.addon.vanilla.ChiseledBookshelfProvider",
        "snownee.jade.addon.vanilla.JukeboxProvider",
        "snownee.jade.addon.vanilla.LecternProvider"
}, remap = false)
public abstract class JadeBlockProvidersLockMixin {
    @Inject(method = "appendServerData(Lnet/minecraft/nbt/CompoundTag;Lsnownee/jade/api/BlockAccessor;)V", at = @At("HEAD"),
            cancellable = true, remap = false, require = 0)
    private void camafy$lockedSendsNothing(CompoundTag data, @Coerce Object accessor, CallbackInfo ci) {
        if (JadeLockedStorage.holdBlockData(accessor)) ci.cancel();
    }
}
