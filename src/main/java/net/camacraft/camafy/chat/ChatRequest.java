package net.camacraft.camafy.chat;

import net.minecraft.server.level.ServerPlayer;

/**
 * A player's chat message as a {@link ChatRouter} sees it. Since 0.1.65.
 *
 * @param sender    who sent it
 * @param text      the message as typed, without a channel prefix
 * @param channel   the channel it asks for: the prefix's, else the sender's picked channel ({@link ChatChannel#TALK} while
 *                  local chat is off and no prefix was typed)
 * @param prefixed  whether a channel prefix picked {@code channel} for this one message
 * @param localChat whether Camafy's local chat is on ({@code [chat] localChat})
 */
public record ChatRequest(ServerPlayer sender, String text, ChatChannel channel, boolean prefixed, boolean localChat) {
}
