package net.camacraft.camafy.mixin.doorcopies;

import net.camacraft.camafy.compat.dimdoors.DoorCopies;
import net.minecraftforge.registries.ForgeRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A registry closes after every mod's turn in a round of register events: the last moment an entry can be added ({@link DoorCopies}). */
@Mixin(value = ForgeRegistry.class, remap = false)
public class ForgeRegistryFreezeMixin {
    @Inject(method = "freeze", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$beforeFreeze(CallbackInfo ci) {
        DoorCopies.beforeFreeze(this);
    }
}
