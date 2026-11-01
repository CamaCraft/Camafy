package net.camacraft.camafy.mixin.chat;

import net.camacraft.camafy.chat.LocalChat;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Local chat (0.1.65, {@link LocalChat}): a player's chat message, a player's {@code /me} and an advancement's chat line
 * are handed to Camafy before vanilla sends them to every player; when Camafy delivers them (to the players its channel
 * or a router chose, through vanilla's own per-player send, still signed) vanilla's broadcast is skipped. Plain
 * cancellable HEAD injections (nothing redirected), so other mods' hooks on these methods keep applying. Left out with
 * {@code -Dcamafy.chatRouting=false}.
 */
@Mixin(PlayerList.class)
public abstract class PlayerListChatMixin {
    @Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            at = @At("HEAD"), cancellable = true)
    private void camafy$chatPlayerBroadcast(PlayerChatMessage message, ServerPlayer sender, ChatType.Bound bound, CallbackInfo ci) {
        if (LocalChat.onPlayerChat((PlayerList) (Object) this, message, sender, bound)) ci.cancel();
    }

    @Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$chatCommandBroadcast(PlayerChatMessage message, CommandSourceStack source, ChatType.Bound bound, CallbackInfo ci) {
        if (LocalChat.onCommandChat((PlayerList) (Object) this, message, source, bound)) ci.cancel();
    }

    @Inject(method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void camafy$chatSystemBroadcast(Component message, boolean overlay, CallbackInfo ci) {
        if (LocalChat.onSystemBroadcast((PlayerList) (Object) this, message, overlay)) ci.cancel();
    }
}
