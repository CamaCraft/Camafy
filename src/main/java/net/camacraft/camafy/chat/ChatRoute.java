package net.camacraft.camafy.chat;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Where a {@link ChatRouter} sends a message: the players who get it (the sender is always added) and the tag shown
 * before the sender's name, or a refusal told to the sender (the message goes nowhere). Since 0.1.65.
 *
 * @param recipients who gets the message
 * @param tag        the coloured channel tag ("[Team]"), or null for a plain line
 * @param label      a short name for logs and the harness ("team", "party", "match")
 * @param refusal    when not null, nothing is sent and the sender is told this
 */
public record ChatRoute(Collection<ServerPlayer> recipients, @Nullable Component tag, String label, @Nullable Component refusal) {
    public static ChatRoute to(Collection<ServerPlayer> recipients, @Nullable Component tag, String label) {
        return new ChatRoute(recipients, tag, label, null);
    }

    public static ChatRoute refuse(Component why) {
        return new ChatRoute(List.of(), null, "refused", why);
    }
}
