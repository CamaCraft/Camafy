package net.camacraft.camafy.mixin.jade;

import net.camacraft.camafy.compat.jade.JadeLockedStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Jade's item list for the block or entity looked at is not sent for a container locked against the player
 * ({@link JadeLockedStorage}, patch {@code jade_locked_storage}, 0.1.134): the head of Jade 11's
 * {@code ItemStorageProvider.putData(Accessor)}, run on the server for each request. Plain Mixin, by name
 * ({@code @Pseudo}), the accessor taken as an {@code Object}; applied only with Jade 11 and Locks Reforged
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "snownee.jade.addon.universal.ItemStorageProvider", remap = false)
public abstract class JadeItemStorageLockMixin {
    @Inject(method = "putData(Lsnownee/jade/api/Accessor;)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$lockedHoldsItems(@Coerce Object accessor, CallbackInfo ci) {
        if (JadeLockedStorage.holdItems(accessor)) ci.cancel();
    }
}
