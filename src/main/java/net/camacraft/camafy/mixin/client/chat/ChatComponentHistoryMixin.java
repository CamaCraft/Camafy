package net.camacraft.camafy.mixin.client.chat;

import net.camacraft.camafy.client.chat.ChatView;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Patch {@code chat_history} (0.1.143): the chat keeps {@code [chat] historyLines} messages instead of 100
 * ({@link ChatView#historyLines}). The 100 is a constant in {@code addMessage}'s two trims (the received messages and
 * the wrapped lines). Another mod that changes the same constant wins: Mixin keeps the change with the higher priority,
 * and with {@code require = 0} this one is left out without an error.
 */
@Mixin(value = ChatComponent.class, priority = 900)
public abstract class ChatComponentHistoryMixin {
    @ModifyConstant(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V",
            constant = @Constant(intValue = 100), require = 0)
    private int camafy$historyLines(int vanilla) {
        return ChatView.historyLines();
    }
}
