package net.camacraft.camafy.mixin.smoothmovement;

import net.camacraft.camafy.compat.smoothmovement.SmoothMovementTicks;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Smooth Movement's lag numbers follow the {@code /tick} command's rate, freeze and sprint (0.1.134, patch
 * {@code smooth_movement_tick_rate}; the cause and the rule are in {@link SmoothMovementTicks}): the tail of its
 * {@code ServerTime.onTick}, run once a server tick. Plain Mixin, by name ({@code @Pseudo}), Smooth Movement 3.x only
 * (gated in {@code CamafyMixinPlugin}); {@code require = 0}, so a build without the method leaves it out.
 */
@Pseudo
@Mixin(targets = "com.smoothmovement.time.ServerTime", remap = false)
public abstract class SmoothMovementServerTimeMixin {
    @Inject(method = "onTick", at = @At("TAIL"), remap = false, require = 0)
    private static void camafy$tickRate(MinecraftServer server, long[] tickTimes, int tickCount, CallbackInfo ci) {
        SmoothMovementTicks.afterTick(server, tickTimes, tickCount);
    }
}
