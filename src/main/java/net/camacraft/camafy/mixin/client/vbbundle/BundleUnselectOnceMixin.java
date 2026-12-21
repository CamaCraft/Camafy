package net.camacraft.camafy.mixin.client.vbbundle;

import net.camacraft.camafy.client.compat.vbbundle.BundleHoverPackets;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla Backport's "nothing selected" for a bundle the cursor is not on is sent only when the bundle had an item
 * selected ({@link BundleHoverPackets}, patch {@code vanilla_backport_bundle_packets}, 0.1.158). By name
 * ({@code @Pseudo}), plain Mixin, optional; Vanilla Backport 1.2 only ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "com.blackgear.vanillabackport.client.api.modules.bundle_ui.BundleMouseActions", remap = false)
public abstract class BundleUnselectOnceMixin {
    @Inject(method = "unselectedBundleItem(Lnet/minecraft/world/item/ItemStack;I)V", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$onlyWhenSelected(ItemStack stack, int slotId, CallbackInfo ci) {
        if (BundleHoverPackets.nothingSelected(stack)) ci.cancel();
    }
}
