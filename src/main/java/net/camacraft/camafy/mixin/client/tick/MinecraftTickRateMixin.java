package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.camacraft.camafy.tick.TickRates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Timer;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.20.3's {@code Minecraft}: the level's tick rate manager ticks at the start of every client tick the game isn't
 * paused for, and the timer's milliseconds a tick are the rate's before every frame ({@code getTickTargetMillis}:
 * the rate's when the game runs normally and slower than 20 a second, else 50).
 *
 * @since 0.1.57
 */
@Mixin(Minecraft.class)
public abstract class MinecraftTickRateMixin {
    @Shadow @Nullable public ClientLevel level;
    @Shadow private volatile boolean pause;
    @Shadow @Final private Timer timer;

    @Inject(method = "tick", at = @At("HEAD"))
    private void camafy$tickRate(CallbackInfo ci) {
        if (level != null && !pause) TickRates.of(level).tick();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Timer;advanceTime(J)I"))
    private void camafy$timerTarget(boolean renderLevel, CallbackInfo ci) {
        ((TimerAccessor) timer).camafy$setMsPerTick(ClientTickRates.targetMillis(level, 50.0F));
    }
}
