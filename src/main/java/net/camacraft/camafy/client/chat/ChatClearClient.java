package net.camacraft.camafy.client.chat;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The client's side of {@code /chat clear} (0.1.143, {@code chat.ChatControl}): the server asked this client to empty
 * its chat. The chat's messages and lines go (the game's own {@code clearMessages}, as on leaving a world), the
 * messages typed stay for the up arrow, and the server's notice is the first line of the empty chat. Library code:
 * nothing until a server asks.
 */
public final class ChatClearClient {
    private static int cleared;

    private ChatClearClient() {}

    public static void clear(Component notice) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) return;
        mc.gui.getChat().clearMessages(false);
        cleared++;
        if (notice != null && !notice.getString().isEmpty()) mc.gui.getChat().addMessage(notice);
    }

    /** How many times a server cleared this client's chat (for the pack harness). */
    public static int cleared() {
        return cleared;
    }
}
