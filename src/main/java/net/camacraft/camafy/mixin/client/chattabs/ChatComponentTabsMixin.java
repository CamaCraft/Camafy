package net.camacraft.camafy.mixin.client.chattabs;

import net.camacraft.camafy.client.chat.ChatView;
import net.camacraft.camafy.client.chattabs.ChatTabsClient;
import net.camacraft.camafy.client.chattabs.ChatTabsHolder;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Patch {@code chat_tabs} (0.1.152): the chat's message list is the tab shown ({@code ChatTabsClient}). A line for a tab
 * not shown is added by the game's own {@code addMessage} into that tab's list (the message list swapped for the call,
 * the drawn lines into a scratch list, the scroll position kept), so every other mod's hooks on it run as usual; a line
 * of no channel shown here is also put into the other tabs. Only {@code @Inject}s (Chat Heads', Quark's, Spiffy HUD's,
 * ImmediatelyFast's and Camafy's own hooks on the same methods stay as they are); the two lists lose their
 * {@code final} for the swap.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentTabsMixin implements ChatTabsHolder {
    @Shadow
    @Final
    @Mutable
    private List<GuiMessage> allMessages;
    @Shadow
    @Final
    @Mutable
    private List<GuiMessage.Line> trimmedMessages;
    @Shadow
    private int chatScrollbarPos;
    @Shadow
    private boolean newMessageSinceScroll;

    @Unique
    private static final List<GuiMessage.Line> CAMAFY_SCRATCH = new ArrayList<>();
    @Unique
    private List<GuiMessage> camafy$keptAll;
    @Unique
    private List<GuiMessage.Line> camafy$keptLines;
    @Unique
    private int camafy$keptPos;
    @Unique
    private boolean camafy$keptNew;
    @Unique
    private int camafy$depth;

    @Override
    public List<GuiMessage> camafy$allMessages() {
        return allMessages;
    }

    @Override
    public void camafy$setAllMessages(List<GuiMessage> list) {
        allMessages = list;
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V",
            at = @At("HEAD"))
    private void camafy$tabsAddStart(Component message, MessageSignature signature, int addedTime, GuiMessageTag tag, boolean onlyTrim,
                                     CallbackInfo ci) {
        if (onlyTrim || camafy$depth++ > 0) return;
        List<GuiMessage> hidden = ChatTabsClient.hiddenListFor();
        if (hidden == null) return;
        camafy$keptAll = allMessages;
        camafy$keptLines = trimmedMessages;
        camafy$keptPos = chatScrollbarPos;
        camafy$keptNew = newMessageSinceScroll;
        allMessages = hidden;
        CAMAFY_SCRATCH.clear();
        trimmedMessages = CAMAFY_SCRATCH;
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;ILnet/minecraft/client/GuiMessageTag;Z)V",
            at = @At("RETURN"))
    private void camafy$tabsAddEnd(Component message, MessageSignature signature, int addedTime, GuiMessageTag tag, boolean onlyTrim,
                                   CallbackInfo ci) {
        if (onlyTrim) return;
        if (--camafy$depth > 0) return;
        camafy$depth = 0;
        if (camafy$keptAll != null) {
            allMessages = camafy$keptAll;
            trimmedMessages = camafy$keptLines;
            // a focused, scrolled chat moved its position for each drawn line (into the scratch list): put it back
            if (chatScrollbarPos != camafy$keptPos) ChatView.shift(camafy$keptPos - chatScrollbarPos);
            chatScrollbarPos = camafy$keptPos;
            newMessageSinceScroll = camafy$keptNew;
            camafy$keptAll = null;
            camafy$keptLines = null;
            CAMAFY_SCRATCH.clear();
            ChatTabsClient.filedHidden();
            return;
        }
        ChatTabsClient.addedShown(allMessages.isEmpty() ? null : allMessages.get(0));
    }

    /** Should another mod's hook have ended the inner call before its return, the swapped lists are put back here. */
    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/GuiMessageTag;)V",
            at = @At("RETURN"))
    private void camafy$tabsAddSafety(Component message, MessageSignature signature, GuiMessageTag tag, CallbackInfo ci) {
        camafy$depth = 0;
        if (camafy$keptAll == null) return;
        allMessages = camafy$keptAll;
        trimmedMessages = camafy$keptLines;
        chatScrollbarPos = camafy$keptPos;
        newMessageSinceScroll = camafy$keptNew;
        camafy$keptAll = null;
        camafy$keptLines = null;
        CAMAFY_SCRATCH.clear();
    }

    @Inject(method = "clearMessages(Z)V", at = @At("RETURN"))
    private void camafy$tabsCleared(boolean history, CallbackInfo ci) {
        ChatTabsClient.cleared();
    }
}
