package net.camacraft.camafy.mixin.chatshare;

import net.camacraft.camafy.chat.ChatShares;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code chat_shares_local} (0.1.152): while Quark handles a player's request to show an item in chat (the work
 * its {@code ShareItemC2SMessage} queues on the server thread), {@link ChatShares} knows who shares, so the line Quark
 * then sends to every player goes only where that player's chat goes ({@code ZetaShareRecipientsMixin}). Quark's
 * cooldown and its own checks run as before. By name, for Quark 4.0 (Zeta 1.0).
 */
@Pseudo
@Mixin(targets = "org.violetmoon.quark.base.network.message.ShareItemC2SMessage", remap = false)
public abstract class QuarkShareItemC2SMixin {
    @Inject(method = "lambda$receive$0(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("HEAD"), remap = false, require = 0)
    private void camafy$shareStart(ServerPlayer sender, CallbackInfo ci) {
        ChatShares.begin(sender);
    }

    @Inject(method = "lambda$receive$0(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"), remap = false, require = 0)
    private void camafy$shareEnd(ServerPlayer sender, CallbackInfo ci) {
        ChatShares.end();
    }
}
