package net.camacraft.camafy.chat;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Things a player shows in chat go where their chat goes (0.1.152, patch {@code chat_shares_local}): Quark's item
 * sharing (an item hovered in a screen and the chat key pressed, Shift+T by default) sent the item's line to every player
 * on the server, past local chat. Now it reaches the players the sharer's chat would reach: those in talk range (shout
 * range on shout), their faction or team, or the players here who may read the channel they talk on (CamaCraft Social's
 * global, staff, party), never someone a chat router keeps away (an isolated match). Each recipient's client files the
 * line under that channel ({@link ChatTabs#tagShare}). Quark's cooldown and its own refusal stay. Mixins
 * {@code chatshare.QuarkShareItemC2SMixin} (marks who shares while Quark handles the request) and
 * {@code chatshare.ZetaShareRecipientsMixin} (the players Quark's network then sends the line to). Server thread.
 */
public final class ChatShares {
    public static final String PATCH = "chat_shares_local";
    private static final ThreadLocal<ServerPlayer> SHARING = new ThreadLocal<>();

    private ChatShares() {}

    /** Quark starts handling {@code sender}'s request to show an item. */
    public static void begin(@Nullable ServerPlayer sender) {
        if (sender == null) SHARING.remove();
        else SHARING.set(sender);
    }

    public static void end() {
        SHARING.remove();
    }

    /** The players a line Quark sends to everyone goes to: the sharer's chat's recipients while a share is handled. */
    public static Iterable<ServerPlayer> recipients(Iterable<ServerPlayer> everyone) {
        ServerPlayer sender = SHARING.get();
        if (sender == null || !Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.chatSharesLocal"))) return everyone;
        try {
            List<ServerPlayer> to = LocalChat.recipientsOf(sender);
            String tab = LocalChat.activeTab(sender);
            for (ServerPlayer p : to) ChatTabs.tagShare(p, tab, sender.getUUID());
            LocalChat.recordShare(sender, tab, to);
            return to;
        } catch (Throwable t) {
            LogOnce.error(Camafy.LOGGER, "camafy-chat-share", "[Camafy] an item shown in chat failed to find its recipients; it reaches only its sharer (logged once)", t);
            return List.of(sender);
        }
    }
}
