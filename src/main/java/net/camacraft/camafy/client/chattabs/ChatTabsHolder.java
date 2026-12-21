package net.camacraft.camafy.client.chattabs;

import net.minecraft.client.GuiMessage;

import java.util.List;

/** What {@code client.chattabs.ChatComponentTabsMixin} gives the chat: its message list, read and replaced. */
public interface ChatTabsHolder {
    List<GuiMessage> camafy$allMessages();

    /** Makes {@code list} the chat's message list (the lines drawn are made again by the caller: {@code rescaleChat}). */
    void camafy$setAllMessages(List<GuiMessage> list);
}
