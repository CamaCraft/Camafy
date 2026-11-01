package net.camacraft.camafy.mixin.client;

import net.camacraft.camafy.client.gui.LoadingFailures;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * In a boot where a mod failed to construct, Forge's loading error screen instead of vanilla's resource pack rollback
 * ({@link LoadingFailures}). Not required: without it there is only no such screen, never a crash at startup.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftLoadingFailureMixin {
    @Inject(method = "rollbackResourcePacks", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$forgeScreenOnBrokenBoot(Throwable failure, CallbackInfo ci) {
        if (LoadingFailures.showForgeScreenInstead(failure)) ci.cancel();
    }
}
