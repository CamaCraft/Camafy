package net.camacraft.camafy.chat;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Every chat channel a player can talk on, under one command (0.1.152): Camafy's own ({@link ChatChannel}: talk,
 * shout, faction, team) and the ones another mod adds through {@link Extra} (CamaCraft Social's global, staff and
 * party). {@code /ch <channel>} picks the channel a player's chat goes to, {@code /ch <channel> <text>} says one line
 * there, and a host's {@code [chat] shortcuts} ({@code g=global}) are one-line commands of their own. Library code: the
 * extra channels are nothing until a mod registers one.
 *
 * <p>Each channel has two permissions, asked through {@link Permissions} (so LuckPerms can hand them out):
 * {@code <mod>.channel.<id>.send} to talk there and {@code <mod>.channel.<id>.read} to get its lines. Camafy's own are
 * {@code camafy.channel.talk|shout|faction|team.send|read}, all open to every player (level 0); shout lines are read
 * with talk's permission (they show in the same place). An extra channel names its own levels.</p>
 */
public final class ChatChannels {
    /** A channel another mod adds (registered once, at its start). Server thread. */
    public interface Extra {
        /** The name typed in {@code /ch <id>}: lower case, one word, not one of Camafy's own. */
        String id();

        /** The mod whose permissions it uses: {@code <modid>.channel.<id>.send} and {@code .read}. */
        String modid();

        /** Its name in tags, tabs and messages ("Global"). */
        Component label();

        /** Its colour (0xRRGGBB) for its tab. */
        int colour();

        /** The operator level that stands for the send permission without a permissions mod. */
        int sendLevel();

        /** The operator level that stands for the read permission without a permissions mod. */
        int readLevel();

        /** Where its tab stands among the others (Camafy's: talk 0, faction 20, team 30). */
        default int order() {
            return 100;
        }

        /** Whether the player can use it at all now (the channel is switched on here, they are in a party). */
        boolean available(ServerPlayer player);

        /** Why the player can't say a line there now (muted, too fast, hidden), or null; the permission is Camafy's check. */
        @Nullable
        Component refusal(ServerPlayer player);

        /**
         * Says one line there (the permission and {@link #refusal} already asked): the mod delivers it, signed, to the
         * players who may read it, calling {@link ChatTabs#tag} for each before sending.
         */
        void say(CommandSourceStack source, PlayerChatMessage message);

        /** The players on this server a line of the player's there would reach, the player too (a shared item goes to them). */
        Collection<ServerPlayer> recipients(ServerPlayer sender);

        /** Whether a player may hide it ({@code /ch hide <id>}): its lines no longer reach them. */
        default boolean hideable() {
            return false;
        }

        default boolean hidden(ServerPlayer player) {
            return false;
        }

        /** Hides or shows it for the player, telling them the outcome. */
        default void setHidden(CommandSourceStack source, ServerPlayer player, boolean hide) {}
    }

    private static final List<Extra> EXTRAS = new CopyOnWriteArrayList<>();
    /** Camafy's channels' tab order. */
    private static final Map<ChatChannel, Integer> ORDER = Map.of(ChatChannel.TALK, 0, ChatChannel.SHOUT, 0,
            ChatChannel.FACTION, 20, ChatChannel.TEAM, 30, ChatChannel.SPECTATORS, 40);

    private ChatChannels() {}

    /** Registers (or replaces, for the same id) a channel. Call it at the mod's start, before commands are registered. */
    public static void register(Extra channel) {
        String id = channel.id().toLowerCase(Locale.ROOT);
        if (ChatChannel.byId(id) != null || id.equals("hide") || id.equals("show") || id.equals("cycle")) {
            throw new IllegalArgumentException("chat channel id taken: " + id);
        }
        EXTRAS.removeIf(e -> e.id().equalsIgnoreCase(id));
        EXTRAS.add(channel);
        EXTRAS.sort(Comparator.comparingInt(Extra::order));
        Permissions.entry(channel.modid(), "channel." + id + ".send", channel.sendLevel());
        Permissions.entry(channel.modid(), "channel." + id + ".read", channel.readLevel());
        Camafy.LOGGER.info("[Camafy] chat channel {} added by {}", id, channel.modid());
    }

    @Nullable
    public static Extra extra(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Extra e : EXTRAS) if (e.id().equalsIgnoreCase(id)) return e;
        return null;
    }

    public static List<Extra> extras() {
        return List.copyOf(EXTRAS);
    }

    /** Asks for Camafy's own channels' permissions at start, so a permissions mod lists them. */
    static void registerNodes() {
        for (ChatChannel c : ChatChannel.values()) {
            if (!c.pickable()) continue;
            Permissions.entry(Camafy.MODID, "channel." + c.id() + ".send", 0);
            if (c != ChatChannel.SHOUT) Permissions.entry(Camafy.MODID, "channel." + c.id() + ".read", 0);
        }
    }

    // ---- permissions --------------------------------------------------------------------------------------------------

    /** Whether the player may talk on the channel {@code id} (Camafy's or an extra one). */
    public static boolean maySend(ServerPlayer player, String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null) return c.pickable() && Permissions.has(player, Camafy.MODID, "channel." + c.id() + ".send", 0);
        Extra x = extra(id);
        return x != null && Permissions.has(player, x.modid(), "channel." + x.id() + ".send", x.sendLevel());
    }

    /** Whether the player may get the channel's lines ({@code id}: Camafy's or an extra one; shout reads as talk). */
    public static boolean mayRead(ServerPlayer player, String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null) {
            if (c == ChatChannel.SPECTATORS) return true;
            ChatChannel read = c == ChatChannel.SHOUT ? ChatChannel.TALK : c;
            return Permissions.has(player, Camafy.MODID, "channel." + read.id() + ".read", 0);
        }
        Extra x = extra(id);
        return x != null && Permissions.has(player, x.modid(), "channel." + x.id() + ".read", x.readLevel());
    }

    /**
     * For a command's {@code requires}: a player who may talk on the channel and can use it now (nobody else picks a
     * channel). The players' command trees are sent again when what they can use changes ({@link #usableSignature}).
     */
    static boolean mayUse(CommandSourceStack source, String id) {
        ServerPlayer p = source.getPlayer();
        return p != null && usable(p, id);
    }

    /** Whether the player may talk on the channel and can use it now (local chat on for Camafy's others than talk). */
    public static boolean usable(ServerPlayer player, String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null && c != ChatChannel.TALK && !ChatConfig.localChat()) return false;
        return maySend(player, id) && available(player, id);
    }

    /** Which channels the player can use now, as a short string (a change sends their command tree again). */
    static String usableSignature(ServerPlayer player) {
        StringBuilder b = new StringBuilder();
        for (String id : allIds()) {
            try {
                if (usable(player, id)) b.append(id).append(',');
            } catch (Throwable t) {
                // a channel whose mod failed: as if it weren't there
            }
        }
        return b.toString();
    }

    /** Whether the player could use the channel right now: has the faction or team, the extra channel says so. */
    public static boolean available(ServerPlayer player, String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null) return LocalChat.available(player, c);
        Extra x = extra(id);
        return x != null && x.available(player);
    }

    // ---- names --------------------------------------------------------------------------------------------------------

    /** The channel's name for messages ("Global" in its colour). */
    public static Component displayName(String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null) return c.displayName();
        Extra x = extra(id);
        if (x == null) return Component.literal(id);
        return x.label().copy().withStyle(s -> s.withColor(x.colour() & 0xFFFFFF));
    }

    /** The tab a channel's lines show in on clients with the per-channel chat ({@link ChatTabs}): shout's are talk's. */
    @Nullable
    public static String tabOf(ChatChannel c) {
        return switch (c) {
            case TALK, SHOUT -> "talk";
            case FACTION -> "faction";
            case TEAM -> "team";
            case SPECTATORS -> null;
        };
    }

    static int order(ChatChannel c) {
        return ORDER.getOrDefault(c, 50);
    }

    /** Every channel id {@code /ch} knows, Camafy's first. */
    public static List<String> allIds() {
        List<String> out = new ArrayList<>();
        for (ChatChannel c : ChatChannel.values()) if (c.pickable()) out.add(c.id());
        for (Extra x : EXTRAS) out.add(x.id());
        return out;
    }

    // ---- the one-line commands ([chat] shortcuts) ----------------------------------------------------------------------

    /** The host's one-line commands, name to channel id ({@code [chat] shortcuts}: "g=global"), in the file's order. */
    public static Map<String, String> shortcuts() {
        Map<String, String> out = new LinkedHashMap<>();
        for (String s : ChatConfig.shortcuts()) {
            if (s == null) continue;
            int eq = s.indexOf('=');
            if (eq <= 0 || eq == s.length() - 1) continue;
            String name = s.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String channel = s.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
            if (!name.matches("[a-z0-9_]{1,16}") || name.equals("ch")) continue;
            if (ChatChannel.byId(channel) == null && extra(channel) == null) continue;
            out.putIfAbsent(name, channel);
        }
        return out;
    }

    /**
     * Whether a command line says something on a channel: {@code /ch <channel> <text>} or a shortcut with its text (for
     * the chat filter, mutes and {@code /chat off}, which treat such a line as chat).
     */
    public static boolean saysSomething(ParseResults<CommandSourceStack> parse) {
        var nodes = parse.getContext().getNodes();
        if (nodes.isEmpty()) return false;
        String root = nodes.get(0).getNode().getName();
        if (!root.equals("ch") && !shortcuts().containsKey(root)) return false;
        for (CommandContextBuilder<CommandSourceStack> b = parse.getContext(); b != null; b = b.getChild()) {
            for (ParsedArgument<CommandSourceStack, ?> a : b.getArguments().values()) {
                if (a.getResult() instanceof MessageArgument.Message) return true;
            }
        }
        return false;
    }

    /** Whether {@code root} (a command's first word, no slash) is {@code ch} or one of the host's one-line commands. */
    public static boolean isChatCommand(String root) {
        if (root == null) return false;
        String r = root.toLowerCase(Locale.ROOT);
        return r.equals("ch") || shortcuts().containsKey(r);
    }
}
