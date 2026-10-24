package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisLocalTime;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.TimeCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code /time set} run on a VS Genesis planet other than the overworld sets that planet's time of day
 * ({@link GenesisLocalTime}, {@code genesis.localTimeOnPlanets}): once every level has been set (Genesis moving its one
 * clock to the value given), before the command answers, so its answer is the time it set there. Applied only with
 * Genesis 0.7.x ({@code CamafyMixinPlugin}); optional.
 */
@Mixin(TimeCommand.class)
public abstract class TimeCommandLocalTimeMixin {
    @Inject(method = "setTime", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/commands/CommandSourceStack;sendSuccess(Ljava/util/function/Supplier;Z)V"))
    private static void camafy$localTime(CommandSourceStack source, int time, CallbackInfoReturnable<Integer> cir) {
        GenesisLocalTime.timeSet(source.getLevel(), time);
    }
}
