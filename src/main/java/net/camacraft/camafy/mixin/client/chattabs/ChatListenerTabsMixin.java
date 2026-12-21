package net.camacraft.camafy.mixin.client.chattabs;

import com.mojang.authlib.GameProfile;
import net.camacraft.camafy.client.chattabs.ChatTabsClient;
import net.minecraft.client.multiplayer.chat.ChatListener;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Patch {@code chat_tabs} (0.1.152): a chat packet the server marked with a channel ({@code chat.ChatTabs}) has its line
 * filed under that channel's tab. The mark is taken as the packet is handled (player chat by its salt and time, a relayed
 * line by its text) and travels with the handler the chat listener runs now or, with the chat delay option, later.
 * Only {@code @Inject} at the head and {@code @ModifyVariable} on the handler, which stack with Chat Heads', Xaero's and
 * FancyMenu's hooks here.
 */
@Mixin(ChatListener.class)
public abstract class ChatListenerTabsMixin {
    @Inject(method = "handlePlayerChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lcom/mojang/authlib/GameProfile;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            at = @At("HEAD"))
    private void camafy$tabsPlayer(PlayerChatMessage message, GameProfile profile, ChatType.Bound bound, CallbackInfo ci) {
        ChatTabsClient.armPlayer(message);
    }

    @Inject(method = "handleDisguisedChatMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/ChatType$Bound;)V",
            at = @At("HEAD"))
    private void camafy$tabsDisguised(Component message, ChatType.Bound bound, CallbackInfo ci) {
        ChatTabsClient.armDisguised(message);
    }

    @ModifyVariable(method = "handleMessage(Lnet/minecraft/network/chat/MessageSignature;Ljava/util/function/BooleanSupplier;)V",
            at = @At("HEAD"), argsOnly = true)
    private BooleanSupplier camafy$tabsHandler(BooleanSupplier handler) {
        return ChatTabsClient.wrap(handler);
    }
}
