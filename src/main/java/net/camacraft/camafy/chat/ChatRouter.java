package net.camacraft.camafy.chat;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * A mod that owns some players' chat (Game Start for players in a match with chat isolation, and for party chat).
 * Registered with {@link LocalChat#registerRouter}; asked for every player chat message before Camafy's own channels,
 * also while local chat is off, so exactly one router delivers each message, always as signed player chat. Server
 * thread only. Since 0.1.65.
 */
public interface ChatRouter {
    /** Takes the message over (a route or a refusal), or null to leave it to the next router and Camafy's channels. */
    @Nullable
    ChatRoute route(ChatRequest request);

    /**
     * Whether {@code listener} may get {@code sender}'s message when Camafy's channels (or vanilla's broadcast) carry it:
     * Game Start keeps outsiders' chat away from players in an isolated match. Default: yes.
     */
    default boolean mayHear(ServerPlayer sender, ServerPlayer listener) {
        return true;
    }
}
