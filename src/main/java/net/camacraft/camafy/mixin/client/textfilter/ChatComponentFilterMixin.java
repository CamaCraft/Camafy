package net.camacraft.camafy.mixin.client.textfilter;

import net.camacraft.camafy.client.textfilter.ClientTextFilter;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The client's text filter (0.1.143) on chat: every line added to the chat (player chat, system lines, command
 * answers; the one-argument {@code addMessage} comes through here too) is filtered once as it arrives, so the chat's
 * history, its wrapping and the narrator all see the filtered line. A line already shown keeps the form it had when it
 * arrived; the next lines take a changed mode.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentFilterMixin {
    @ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("HEAD"), argsOnly = true)
    private Component camafy$filterChat(Component message) {
        return ClientTextFilter.filter(message);
    }
}
