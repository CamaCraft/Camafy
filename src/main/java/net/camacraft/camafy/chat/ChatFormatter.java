package net.camacraft.camafy.chat;

import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * How a player's chat line is laid out (0.1.134): the mod that formats chat (CamaCraft Social: rank prefixes, nicknames,
 * its own layout) answers the chat type and the names a line is sent with, for every line {@link LocalChat} delivers
 * (a router's, a channel's) and, once a formatter is set, for plain public chat too, which Camafy then delivers itself
 * to everyone who may hear it. The message stays the sender's signed {@link PlayerChatMessage}: only what stands round
 * it changes. One formatter per server ({@link LocalChat#setFormatter}); without one lines look as before.
 */
public interface ChatFormatter {
    /**
     * The bound to send {@code message} with, or null to keep Camafy's own (vanilla's line, the tag before the name).
     *
     * @param bound   vanilla's bound for the line (its chat type and the sender's display name)
     * @param tag     the channel's or the router's tag ("[Shout]", "[Team]"), or null for a plain line
     * @param channel a short id of the route: a {@link ChatChannel}'s id, a router's label, or {@code all}
     */
    @Nullable
    ChatType.Bound format(ServerPlayer sender, PlayerChatMessage message, ChatType.Bound bound, @Nullable Component tag, String channel);

    /**
     * A command's message ({@code /msg}: commands don't pass Forge's {@code ServerChatEvent}) as it is shown: the same
     * message with other unsigned content (the sender's colour codes turned into colours), or the message itself.
     * {@code sender} is null for the console.
     */
    default PlayerChatMessage content(@Nullable ServerPlayer sender, PlayerChatMessage message) {
        return message;
    }
}
