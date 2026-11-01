package net.camacraft.camafy.mixin.sereneseasons;

import net.camacraft.camafy.season.impl.SeasonClock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Serene Seasons 9.x counts its season from the changes of {@code Level.getDayTime()} every level tick; with VS Genesis
 * that is the sun's time of day, which wraps every day, so the count went back a day at every wrap and the season never
 * moved. While Camafy drives its counter ({@code seasons.driveSereneSeasons}, {@code season.impl.SeasonClock}) its own
 * advance is stood down. By name ({@code @Pseudo}: Camafy doesn't compile against Serene Seasons); the handler takes
 * no arguments, so GlitchCore's event type isn't needed either. Applied only with Serene Seasons 9.x
 * ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.SeasonHandler", remap = false)
public abstract class SeasonHandlerClockMixin {
    @Inject(method = "onLevelTick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void camafy$camafyDrivesTheClock(CallbackInfo ci) {
        if (SeasonClock.drivesSereneSeasons()) ci.cancel();
    }
}
