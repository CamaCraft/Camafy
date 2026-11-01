package net.camacraft.camafy.mixin.client.voicechat;

import net.camacraft.camafy.client.voicechat.TeamVoiceClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Camafy's team voice key opens the microphone as Simple Voice Chat's push to talk does (hold mode only,
 * {@code client.voicechat.TeamVoiceClient}): Simple Voice Chat 2.6's push-to-talk processor sends microphone packets
 * only while {@code PTTKeyHandler.isPTTDown()} answers true. Its own answer is recorded first, so the team mark can tell
 * a team burst's tail from Simple Voice Chat's own key. Plain Mixin, by name ({@code @Pseudo}), applied only with Simple
 * Voice Chat 2.6.x and team voice not switched off for the run ({@code CamafyMixinPlugin}). Since 0.1.65.
 */
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.PTTKeyHandler", remap = false)
public abstract class PttKeyHandlerTeamVoiceMixin {
    @Inject(method = "isPTTDown", at = @At("RETURN"), cancellable = true, remap = false)
    private void camafy$teamKeyTalks(CallbackInfoReturnable<Boolean> cir) {
        boolean own = cir.getReturnValueZ();
        TeamVoiceClient.rawPtt(own);
        if (!own && TeamVoiceClient.opensMic()) cir.setReturnValue(true);
    }
}
