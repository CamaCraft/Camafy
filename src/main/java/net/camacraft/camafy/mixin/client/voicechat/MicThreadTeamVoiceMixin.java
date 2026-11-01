package net.camacraft.camafy.mixin.client.voicechat;

import net.camacraft.camafy.client.voicechat.TeamVoiceClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Marks team voice in the microphone packets themselves ({@code compat.voicechat.TeamVoice#TEAM_MARK} in the sequence
 * number of the {@code MicPacket} that Simple Voice Chat 2.6's {@code MicThread} builds for each 20 ms frame and for the
 * empty packet that ends a burst). The server's plugin routes each packet by its own mark and takes the bit out again,
 * so the first and last packets at a key's edges can't overtake a separate key message. Plain Mixin, by name
 * ({@code @Pseudo}), applied only with Simple Voice Chat 2.6.x ({@code CamafyMixinPlugin}). Since 0.1.65.
 */
@Pseudo
@Mixin(targets = "de.maxhenkel.voicechat.voice.client.MicThread", remap = false)
public abstract class MicThreadTeamVoiceMixin {
    @ModifyArg(method = "sendAudioPacket", remap = false,
            at = @At(value = "INVOKE", target = "Lde/maxhenkel/voicechat/voice/common/MicPacket;<init>([BZJ)V", remap = false), index = 2)
    private long camafy$markAudio(long sequence) {
        return TeamVoiceClient.mark(sequence, false);
    }

    @ModifyArg(method = "sendStopPacket", remap = false,
            at = @At(value = "INVOKE", target = "Lde/maxhenkel/voicechat/voice/common/MicPacket;<init>([BZJ)V", remap = false), index = 2)
    private long camafy$markStop(long sequence) {
        return TeamVoiceClient.mark(sequence, true);
    }
}
