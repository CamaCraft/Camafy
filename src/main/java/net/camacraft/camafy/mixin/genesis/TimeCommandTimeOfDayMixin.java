package net.camacraft.camafy.mixin.genesis;

import net.camacraft.camafy.compat.genesis.GenesisSkyClock;
import net.minecraft.server.commands.TimeCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The time command's day time is the time of day again under VS Genesis 0.7 ({@link GenesisSkyClock},
 * {@code genesis.timeCommandShowsTimeOfDay}). Genesis replaces {@code TimeCommand.getDayTime} with its whole clock cut
 * to {@code Integer.MAX_VALUE}; its replacement never calls the original, so this redirects the calls to it instead:
 * {@code /time add} and {@code /time set} (the answer and the command's result) and {@code /time query daytime} (its
 * lambda). Genesis' change to what {@code /time add} adds to is a different call and stays. Applied only with Genesis
 * 0.7.x ({@code CamafyMixinPlugin}); every redirect optional.
 */
@Mixin(value = TimeCommand.class, priority = 900)
public abstract class TimeCommandTimeOfDayMixin {
    @Shadow
    private static int getDayTime(ServerLevel level) {
        throw new AssertionError();
    }

    // the daytime query's lambda has no mapping: its development name, and its name in the release (SRG)
    @Redirect(method = {"addTime", "setTime", "lambda$register$7", "m_139085_"}, require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/commands/TimeCommand;getDayTime(Lnet/minecraft/server/level/ServerLevel;)I"))
    private static int camafy$timeOfDay(ServerLevel level) {
        return GenesisSkyClock.timeCommandShowsTimeOfDay() ? GenesisSkyClock.timeOfDay(level) : getDayTime(level);
    }
}
