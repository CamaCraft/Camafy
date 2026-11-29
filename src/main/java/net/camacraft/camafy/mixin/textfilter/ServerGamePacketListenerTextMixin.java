package net.camacraft.camafy.mixin.textfilter;

import net.camacraft.camafy.chat.TextFilterHooks;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** Sign lines and book pages and title: vanilla sends the lists through this method to the player's text filter. Patch {@code text_filters}. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerTextMixin {
    @ModifyVariable(method = "filterTextPacket(Ljava/util/List;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"), argsOnly = true, require = 0)
    private List<String> camafy$filterLines(List<String> lines) {
        return TextFilterHooks.lines(lines);
    }
}
