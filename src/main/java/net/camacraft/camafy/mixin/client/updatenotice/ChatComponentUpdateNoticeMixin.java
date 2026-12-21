package net.camacraft.camafy.mixin.client.updatenotice;

import net.camacraft.camafy.client.updatenotice.UpdateNotices;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Patch {@code update_notices_hidden} (0.1.152): a mod's update notice never reaches the chat. Every new line comes
 * through this {@code addMessage} (the one-argument form, server lines and other mods' direct adds included); the chat's
 * rewrapping on a resize goes through the private one and is left alone. Plain Mixin, a cancelling {@code @Inject} at
 * the head, which stacks with other mods' injections here.
 */
@Mixin(value = ChatComponent.class, priority = 900)
public abstract class ChatComponentUpdateNoticeMixin {
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("HEAD"), cancellable = true)
    private void camafy$hideUpdateNotice(Component message, MessageSignature signature, GuiMessageTag tag, CallbackInfo ci) {
        if (UpdateNotices.hide(message)) ci.cancel();
    }
}
