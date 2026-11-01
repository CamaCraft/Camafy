package net.camacraft.camafy.mixin.client.tick;

import net.camacraft.camafy.client.tick.ClientTickRates;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 1.20.3's effect durations (the inventory's effect list, potion and arrow tooltips) are shown in real seconds at
 * the game's rate ({@code MobEffectUtil.formatDuration(effect, factor, ticksPerSecond)}); 1.20.1 assumed 20 a second.
 * Client only: the method is only called by screens and tooltips.
 *
 * @since 0.1.57
 */
@Mixin(MobEffectUtil.class)
public abstract class MobEffectUtilTickRateMixin {
    @Inject(method = "formatDuration", at = @At("HEAD"), cancellable = true)
    private static void camafy$durationAtTheRate(MobEffectInstance effect, float durationFactor, CallbackInfoReturnable<Component> cir) {
        float ticksPerSecond = ClientTickRates.tickrate();
        if (ticksPerSecond == 20.0F || effect.isInfiniteDuration()) return;
        int ticks = Mth.floor((float) effect.getDuration() * durationFactor);
        cir.setReturnValue(Component.literal(ClientTickRates.formatTickDuration(ticks, ticksPerSecond)));
    }
}
