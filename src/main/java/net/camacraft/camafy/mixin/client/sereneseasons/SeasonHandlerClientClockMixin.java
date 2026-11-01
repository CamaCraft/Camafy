package net.camacraft.camafy.mixin.client.sereneseasons;

import net.camacraft.camafy.client.season.ClientSeasons;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Serene Seasons 9.x's client counts its own season: every client tick it adds one to its counter (no daylight cycle
 * check, no clock rate) and is set back only when the server sends it the counter, and it re-renders every chunk when
 * its sub-season changes. Under Camafy's clock (with VS Genesis about a third of a day-time tick a tick, stopped with the
 * daylight cycle) the client ran ahead of the server's season and over a sub-season's edge on its own, so the vanilla
 * chunks took one sub-season's colours while Distant Horizons' LODs, rebuilt for the season Camafy had synced, kept the
 * other's (the owner, 2026-10-28: "the grass color tint in my render distance versus distant horizons LODs are different
 * colors"). While the server has told this client its season ({@code camafy:seasons}), the counter is set from it before
 * Serene Seasons' own step ({@link ClientSeasons#sereneCounterBeforeItsStep}), which then lands on the server's season and
 * runs its own sub-season check and re-render. By name ({@code @Pseudo}); the handler's GlitchCore event isn't named
 * either. Applied only with Serene Seasons 9.x ({@code CamafyMixinPlugin}).
 */
@Pseudo
@Mixin(targets = "sereneseasons.season.SeasonHandlerClient", remap = false)
public abstract class SeasonHandlerClientClockMixin {
    @Inject(method = "onClientTick", at = @At("HEAD"), remap = false, require = 0)
    private static void camafy$serverSeasonOnTheClient(CallbackInfo ci) {
        ClientSeasons.sereneCounterBeforeItsStep();
    }
}
