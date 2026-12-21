package net.camacraft.camafy.chat;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The server's side of the chat with a history per channel (0.1.152): once a mod turns it on ({@link #enable}: CamaCraft
 * Social, whose network channels make the view worth having), every client with Camafy is told which channels its player
 * has, which one they talk on and whether they may talk on each ({@link State}), and every channel line delivered to it
 * is marked with its channel just before it goes out ({@link Tag}). The line itself stays the signed player chat message
 * it was (chat reporting, Chat Heads); the mark names it by its salt and time (player chat), its text (a line relayed
 * from another server) or its sender (an item shown in chat). The client's patch {@code chat_tabs} keeps a history per
 * channel and shows the channels as tabs on the chat screen; lines without a mark (system lines, command answers,
 * whispers, deaths, joins, announcements, a match's chat) show in every tab. Without a mod turning it on (single
 * player, a server without Social) nothing is sent and the chat stays one history. Over {@code camafy:chattabs}
 * (clientbound, optional both ways). {@code -Dcamafy.chatTabs=false} sends nothing. Server thread.
 */
public final class ChatTabs {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("chattabs"), "1");
    public static final byte KIND_PLAYER = 0;
    public static final byte KIND_DISGUISED = 1;
    public static final byte KIND_SHARE = 2;
    /**
     * How often each player's channels are looked at again (a permission given or taken through a permissions mod, a
     * faction joined), in ticks: half a second, each player on their own tick of the ten (a tenth of the players a tick).
     */
    private static final int REFRESH_TICKS = 10;

    private static volatile String enabledBy;
    private static final Map<UUID, String> LAST_SENT = new ConcurrentHashMap<>();
    private static boolean registered;

    private ChatTabs() {}

    /** Called once from {@link LocalChat#init}. */
    static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(State.class, State::encode, State::decode, State::handle);
        NET.clientbound(Tag.class, Tag::encode, Tag::decode, Tag::handle);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                USABLE.put(p.getUUID(), ChatChannels.usableSignature(p)); // the tree just sent at login matches it
                refresh(p);
            }
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            LAST_SENT.remove(e.getEntity().getUUID());
            USABLE.remove(e.getEntity().getUUID());
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase != TickEvent.Phase.END) return;
            int slot = e.getServer().getTickCount() % REFRESH_TICKS;
            List<ServerPlayer> players = e.getServer().getPlayerList().getPlayers();
            for (int i = slot; i < players.size(); i += REFRESH_TICKS) channelsChanged(players.get(i));
        });
    }

    /**
     * Looks at the player's channels again now (a team or party change reports it; every 2 seconds otherwise, for a
     * permission given): when what they can use changed, their command tree goes again ({@code /ch} and the shortcuts
     * offer what they can use now), and their client's tabs follow.
     */
    public static void channelsChanged(ServerPlayer p) {
        String usable = ChatChannels.usableSignature(p);
        String before = USABLE.put(p.getUUID(), usable);
        if (before != null && !before.equals(usable)) p.server.getCommands().sendCommands(p);
        if (enabled()) refresh(p);
    }

    /** The channels each player could use when their command tree last went ({@link ChatChannels#usableSignature}). */
    private static final Map<UUID, String> USABLE = new ConcurrentHashMap<>();

    /** Turns the per-channel chat on for this server's clients ({@code by}: the mod, for the log). */
    public static void enable(String by) {
        if (enabledBy == null) Camafy.LOGGER.info("[Camafy] the chat has a history per channel on this server's clients (turned on by {})", by);
        enabledBy = by;
    }

    public static boolean enabled() {
        return enabledBy != null && !"false".equals(System.getProperty("camafy.chatTabs"));
    }

    /** Whether the player's client keeps a history per channel (it has the channel; the patch is the client's own). */
    public static boolean shows(ServerPlayer player) {
        return enabled() && NET.hasChannel(player);
    }

    // ---- marks --------------------------------------------------------------------------------------------------------

    /** Marks the chat line {@code message} about to go to {@code to} as belonging to the tab {@code tab} (null: no mark). */
    public static void tag(ServerPlayer to, @Nullable String tab, PlayerChatMessage message) {
        if (tab == null || message == null || !shows(to)) return;
        if (message.isSystem()) NET.toPlayer(to, new Tag(KIND_DISGUISED, disguisedKey(message.decoratedContent()), tab));
        else NET.toPlayer(to, new Tag(KIND_PLAYER, playerKey(message), tab));
    }

    /** Marks the item {@code sender} shows in chat (Quark's Shift+T), about to go to {@code to}, as the tab's. */
    public static void tagShare(ServerPlayer to, @Nullable String tab, UUID sender) {
        if (tab == null || sender == null || !shows(to)) return;
        NET.toPlayer(to, new Tag(KIND_SHARE, shareKey(sender), tab));
    }

    /** A player chat message's key: its salt and time, both sent with it. */
    public static long playerKey(PlayerChatMessage message) {
        return message.salt() * 31L + message.timeStamp().toEpochMilli();
    }

    /** A relayed (system) line's key: its text. */
    public static long disguisedKey(Component content) {
        return content == null ? 0 : content.getString().hashCode();
    }

    public static long shareKey(UUID sender) {
        return sender.getMostSignificantBits() ^ sender.getLeastSignificantBits();
    }

    // ---- the player's channels ------------------------------------------------------------------------------------------

    /** One tab: the channel's id, its name, colour, and whether the player may talk there. */
    public record TabInfo(String id, Component label, int colour, boolean canSend) {}

    /** Sends the player's channels when they changed since the last time (or never went). */
    public static void refresh(ServerPlayer player) {
        if (!shows(player)) return;
        List<TabInfo> tabs = tabsOf(player);
        String active = activeTab(player, tabs);
        StringBuilder sig = new StringBuilder(active);
        for (TabInfo t : tabs) sig.append('|').append(t.id()).append(t.canSend() ? '+' : '-');
        String now = sig.toString();
        if (now.equals(LAST_SENT.get(player.getUUID()))) return;
        LAST_SENT.put(player.getUUID(), now);
        NET.toPlayer(player, new State(active, tabs));
    }

    /** Sends the player's channels now, changed or not. */
    public static void resend(ServerPlayer player) {
        LAST_SENT.remove(player.getUUID());
        refresh(player);
    }

    /** The tabs the player has now: the channels they may read and can use, in their order. */
    public static List<TabInfo> tabsOf(ServerPlayer player) {
        record Ordered(int order, TabInfo tab) {}
        List<Ordered> out = new ArrayList<>();
        boolean local = ChatConfig.localChat();
        for (ChatChannel c : new ChatChannel[]{ChatChannel.TALK, ChatChannel.FACTION, ChatChannel.TEAM}) {
            if (c != ChatChannel.TALK && (!local || !LocalChat.available(player, c))) continue;
            if (!ChatChannels.mayRead(player, c.id())) continue;
            Component label = Component.translatableWithFallback("camafy.chat.channel." + c.id(), c.label());
            Integer colour = c.colour().getColor();
            out.add(new Ordered(ChatChannels.order(c), new TabInfo(c.id(), label, colour == null ? 0xAAAAAA : colour,
                    ChatChannels.maySend(player, c.id()))));
        }
        for (ChatChannels.Extra x : ChatChannels.extras()) {
            try {
                if (!x.available(player) || x.hidden(player) || !ChatChannels.mayRead(player, x.id())) continue;
                out.add(new Ordered(x.order(), new TabInfo(x.id(), x.label(), x.colour() & 0xFFFFFF, ChatChannels.maySend(player, x.id()))));
            } catch (Throwable t) {
                net.camacraft.camafy.util.log.LogOnce.error(Camafy.LOGGER, "camafy-chat-tabs-" + x.id(),
                        "[Camafy] chat channel {} failed while its tab was worked out; it is left out (logged once)", x.id(), t);
            }
        }
        out.sort(Comparator.comparingInt(Ordered::order));
        List<TabInfo> tabs = new ArrayList<>(out.size());
        for (Ordered o : out) tabs.add(o.tab());
        return tabs;
    }

    private static String activeTab(ServerPlayer player, List<TabInfo> tabs) {
        String id = LocalChat.activeId(player);
        ChatChannel c = ChatChannel.byId(id);
        String tab = c != null ? ChatChannels.tabOf(c) : id;
        for (TabInfo t : tabs) if (t.id().equals(tab)) return tab;
        return tabs.isEmpty() ? "talk" : tabs.get(0).id();
    }

    // ---- messages -------------------------------------------------------------------------------------------------------

    /** The player's tabs and the one they talk on; no tabs: one history again. */
    public record State(String active, List<TabInfo> tabs) {
        static void encode(State m, FriendlyByteBuf buf) {
            buf.writeUtf(m.active, 32);
            buf.writeVarInt(m.tabs.size());
            for (TabInfo t : m.tabs) {
                buf.writeUtf(t.id(), 32);
                buf.writeComponent(t.label());
                buf.writeInt(t.colour());
                buf.writeBoolean(t.canSend());
            }
        }

        static State decode(FriendlyByteBuf buf) {
            String active = buf.readUtf(32);
            int n = Math.min(buf.readVarInt(), 16);
            List<TabInfo> tabs = new ArrayList<>(n);
            for (int i = 0; i < n; i++) tabs.add(new TabInfo(buf.readUtf(32), buf.readComponent(), buf.readInt(), buf.readBoolean()));
            return new State(active, tabs);
        }

        static void handle(State m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.chattabs.ChatTabsClient.onState(m.active, m.tabs));
        }
    }

    /** The next chat line with this key belongs to the tab. */
    public record Tag(byte kind, long key, String tab) {
        static void encode(Tag m, FriendlyByteBuf buf) {
            buf.writeByte(m.kind);
            buf.writeLong(m.key);
            buf.writeUtf(m.tab, 32);
        }

        static Tag decode(FriendlyByteBuf buf) {
            return new Tag(buf.readByte(), buf.readLong(), buf.readUtf(32));
        }

        static void handle(Tag m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.chattabs.ChatTabsClient.onTag(m.kind, m.key, m.tab));
        }
    }
}
