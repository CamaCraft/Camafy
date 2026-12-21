package net.camacraft.camafy.mixin.chatshare;

import net.camacraft.camafy.chat.ChatShares;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Patch {@code chat_shares_local} (0.1.152): Zeta's "send to every player" ({@code ZetaNetworkHandler.sendToAllPlayers},
 * which hands the server's player list to {@code sendToPlayers}) gets the sharer's chat recipients instead while Quark
 * shows an item ({@link ChatShares#recipients}); any other message goes to everyone as before. By name, for Zeta 1.0.
 */
@Pseudo
@Mixin(targets = "org.violetmoon.zeta.network.ZetaNetworkHandler", remap = false)
public abstract class ZetaShareRecipientsMixin {
    @ModifyArg(method = "sendToAllPlayers", remap = false, require = 0, index = 1,
            at = @At(value = "INVOKE", remap = false,
                    target = "Lorg/violetmoon/zeta/network/ZetaNetworkHandler;sendToPlayers(Lorg/violetmoon/zeta/network/IZetaMessage;Ljava/lang/Iterable;)V"))
    private Iterable<ServerPlayer> camafy$shareRecipients(Iterable<ServerPlayer> everyone) {
        return ChatShares.recipients(everyone);
    }
}
