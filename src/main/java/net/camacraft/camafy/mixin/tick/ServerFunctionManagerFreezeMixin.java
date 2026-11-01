package net.camacraft.camafy.mixin.tick;

import net.camacraft.camafy.tick.TickRates;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerFunctionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's {@code ServerFunctionManager.tick}: the {@code #minecraft:tick} functions, and {@code #minecraft:load}
 * after a reload, run only while the game runs normally.
 *
 * @since 0.1.57
 */
@Mixin(ServerFunctionManager.class)
public abstract class ServerFunctionManagerFreezeMixin {
    @Shadow @Final MinecraftServer server;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void camafy$frozenFunctions(CallbackInfo ci) {
        if (!TickRates.of(server).runsNormally()) ci.cancel();
    }
}
