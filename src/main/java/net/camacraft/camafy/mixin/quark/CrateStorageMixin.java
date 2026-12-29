package net.camacraft.camafy.mixin.quark;

import net.camacraft.camafy.compat.quark.CrateContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Quark's crate asks Forge for its own storage every time, and works on a new, empty one when it doesn't recognize what it gets
 * (patch {@code quark_crate_storage}). Locks Reforged hands out the storage of every container in a wrapper that keeps hoppers
 * and pipes out of a locked one, so what a player put into a crate was gone when the screen closed. Supplementaries' ropes take
 * a crate out of the world before they save it, and nothing is handed out any more by then. Here the crate keeps the storage
 * it made and never makes a second one. By name.
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.addons.oddities.block.be.CrateBlockEntity", remap = false)
public abstract class CrateStorageMixin {

    @Unique
    @Nullable
    private IItemHandler camafy$own;

    @Shadow(remap = false)
    protected abstract IItemHandler createUnSidedHandler();

    /** Forge asks for a new one after the crate was out of the world, Locks Reforged when a lock closes. */
    @Inject(method = "createUnSidedHandler", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$theOneItHas(CallbackInfoReturnable<IItemHandler> cir) {
        if (camafy$own != null) cir.setReturnValue(camafy$own);
    }

    @Inject(method = "createUnSidedHandler", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$keepsIt(CallbackInfoReturnable<IItemHandler> cir) {
        IItemHandler made = cir.getReturnValue();
        if (made == null || !made.getClass().getSimpleName().equals("CrateItemHandler")) return;
        camafy$own = made;
        if (made instanceof CrateContents contents) contents.camafy$belongsTo((BlockEntity) (Object) this);
    }

    @Inject(method = "itemHandler", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$itsOwn(CallbackInfoReturnable<Object> cir) {
        if (camafy$own == null) createUnSidedHandler();
        if (camafy$own != null) cir.setReturnValue(camafy$own);
    }

    /** Quark only looks what it could take out here: a machine that takes items out of the crate as a container got them again and again. */
    @Inject(method = "m_7407_(II)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$takesOut(int slot, int count, CallbackInfoReturnable<ItemStack> cir) {
        if (camafy$own != null) cir.setReturnValue(camafy$own.extractItem(slot, count, false));
    }

    @Inject(method = "m_8016_(I)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void camafy$takesTheStackOut(int slot, CallbackInfoReturnable<ItemStack> cir) {
        if (camafy$own != null) cir.setReturnValue(camafy$own.extractItem(slot, 64, false));
    }
}
