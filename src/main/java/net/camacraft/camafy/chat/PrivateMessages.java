package net.camacraft.camafy.chat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.camacraft.camafy.Camafy;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Private messages (0.1.123): {@code /msg}, {@code /tell} and {@code /w} as vanilla has them, with room for a mod that
 * reaches players this server doesn't have (CamaCraft Social: players online on another server of the network) and
 * one that says who may whisper to whom (an ignore list).
 *
 * <p>While no mod registers a {@link Handler} nothing changes: the commands stay vanilla's. Once one is registered,
 * Camafy puts its own copy of vanilla's command in their place each time the commands are built (the same arguments,
 * so a client parses and signs it as before; the same chat types; the signed message delivered with
 * {@code ServerPlayer.sendChatMessage}, as vanilla's loop does), and its copy asks the handlers:</p>
 * <ul>
 *   <li>{@link Handler#refuse} before a whisper reaches a player here (the sender is told why, the player gets
 *   nothing);</li>
 *   <li>{@link Handler#delivered} after it did (a reply target, a staff member's social spy);</li>
 *   <li>{@link Handler#elsewhere} when the target is a plain name that is no player here (not a selector, not a
 *   UUID), or (0.1.158) the name of a player here whose transfer to another server is under way
 *   ({@code ServerNetwork.departures}: their switch sent, the logout not here yet): the first handler that takes it
 *   delivers it its own way and tells the sender; when none does, the sender gets vanilla's "No player was found";</li>
 *   <li>{@link Handler#names} for the target's completion: the names a handler adds to this server's players. The
 *   target argument asks the server for its suggestions (a vanilla client does that for any argument with server-side
 *   suggestions), so nothing is needed on the client.</li>
 * </ul>
 * {@link #whisper} sends a whisper on this server the same way (a reply command). Server thread only.
 * {@code -Dcamafy.privateMessages=false} leaves vanilla's commands in place whatever is registered.
 */
public final class PrivateMessages {
    /** What a mod adds to private messages. Every method has a default that changes nothing. */
    public interface Handler {
        /** Why {@code source} may not whisper to {@code recipient} (told to the sender), or null to let it through. */
        @Nullable
        default Component refuse(CommandSourceStack source, ServerPlayer recipient) {
            return null;
        }

        /** A whisper reached {@code recipient} on this server. */
        default void delivered(CommandSourceStack source, ServerPlayer recipient, PlayerChatMessage message) {
        }

        /**
         * {@code name} is no player on this server: true when the handler takes the message (it delivers it, or tells
         * the sender why it can't), false to leave it to the next handler and, after the last, to vanilla's error.
         * Called once the message is resolved (signed, decorated): {@code message.signedContent()} is the text typed.
         */
        default boolean elsewhere(CommandSourceStack source, String name, PlayerChatMessage message) {
            return false;
        }

        /** Names to suggest for the target beside this server's players (players online elsewhere). */
        default Collection<String> names(CommandSourceStack source) {
            return List.of();
        }

        /**
         * How a whisper delivered on this server is laid out (0.1.161): the chat type and names of the sender's own line
         * ({@code sent} true: vanilla's "You whisper to Name: ...") or of the recipient's (false: "Name whispers to you:
         * ..."). {@code vanilla} is the game's own; null (the default) keeps it. The message itself stays the sender's
         * signed message either way: only what stands round it changes. The first handler that answers decides.
         */
        @Nullable
        default ChatType.Bound layout(CommandSourceStack source, ServerPlayer recipient, boolean sent, ChatType.Bound vanilla) {
            return null;
        }
    }

    private record Entry(ResourceLocation id, Handler handler) {}

    private static final List<Entry> HANDLERS = new CopyOnWriteArrayList<>();
    /** A player name as a target: a selector or a UUID is never sent elsewhere. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static volatile boolean installed;
    private static volatile boolean warned;

    private PrivateMessages() {}

    /** Called from {@link LocalChat#init}. */
    static void init(IEventBus forge) {
        // after the mods' own commands (vanilla's are in the dispatcher before the event), so the copy is the last word
        forge.addListener(EventPriority.LOWEST, (RegisterCommandsEvent e) -> install(e.getDispatcher()));
    }

    /** Registers (or replaces, for the same id) a handler. Register at mod construction, before a server builds its commands. */
    public static void register(ResourceLocation id, Handler handler) {
        if (id == null || handler == null) return;
        HANDLERS.removeIf(e -> e.id.equals(id));
        HANDLERS.add(new Entry(id, handler));
    }

    public static void unregister(ResourceLocation id) {
        HANDLERS.removeIf(e -> e.id.equals(id));
    }

    /**
     * Whether a mod registered a handler (CamaCraft Social): then {@code /msg} is Camafy's from the next command build on,
     * and a mod with whispers of its own (Game Start's {@code /gs msg} and {@code /pm}) leaves them out. Unlike
     * {@link #active} this is known from mod construction on, before any server builds its commands. (0.1.125)
     */
    public static boolean handled() {
        return !HANDLERS.isEmpty() && !"false".equals(System.getProperty("camafy.privateMessages"));
    }

    /** Whether Camafy's copy of {@code /msg} is in the running server's commands. */
    public static boolean active() {
        return installed;
    }

    // ------------------------------------------------------------------ the command

    private static void install(CommandDispatcher<CommandSourceStack> d) {
        installed = false;
        if (HANDLERS.isEmpty() || "false".equals(System.getProperty("camafy.privateMessages"))) return;
        RootCommandNode<CommandSourceStack> root = d.getRoot();
        if (!removeRoot(root, "msg", "tell", "w")) return;
        LiteralCommandNode<CommandSourceStack> msg = d.register(Commands.literal("msg")
                .then(Commands.argument("targets", EntityArgument.players()).suggests(PrivateMessages::suggest)
                        .then(Commands.argument("message", MessageArgument.message()).executes(PrivateMessages::run))));
        d.register(Commands.literal("tell").redirect(msg));
        d.register(Commands.literal("w").redirect(msg));
        installed = true;
    }

    /** Takes vanilla's nodes out of the root (Brigadier has no call for it). False, with one warning, when it can't. */
    @SuppressWarnings("unchecked")
    private static boolean removeRoot(RootCommandNode<CommandSourceStack> root, String... names) {
        try {
            Field children = CommandNode.class.getDeclaredField("children");
            Field literals = CommandNode.class.getDeclaredField("literals");
            children.setAccessible(true);
            literals.setAccessible(true);
            Map<String, ?> c = (Map<String, ?>) children.get(root);
            Map<String, ?> l = (Map<String, ?>) literals.get(root);
            for (String n : names) {
                c.remove(n);
                l.remove(n);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                Camafy.LOGGER.warn("[Camafy] /msg stays vanilla's: its node couldn't be replaced ({})", e.toString());
            }
            return false;
        }
    }

    private static int run(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        EntitySelector selector = ctx.getArgument("targets", EntitySelector.class);
        List<ServerPlayer> found = selector.findPlayers(source);
        // 0.1.158: a player named whose hop to another server is under way (its switch sent, their logout not here yet)
        // is reached as one elsewhere: a line sent to them here now is lost with the connection they are leaving
        List<ServerPlayer> leavingHere = List.of();
        if (found.size() == 1 && !HANDLERS.isEmpty() && leaving(found.get(0)) && typedName(ctx) != null) {
            leavingHere = found;
            found = List.of();
        }
        if (found.isEmpty()) {
            String name = typedName(ctx);
            if (name == null || HANDLERS.isEmpty()) throw EntityArgument.NO_PLAYERS_FOUND.create();
            List<ServerPlayer> stillHere = leavingHere;
            MessageArgument.resolveChatMessage(ctx, "message", message -> {
                for (Entry e : HANDLERS) {
                    try {
                        if (e.handler.elsewhere(source, name, message)) return;
                    } catch (RuntimeException ex) {
                        Camafy.LOGGER.warn("[Camafy] private message handler {} failed: {}", e.id, ex.toString());
                    }
                }
                // nobody took the player who is leaving: here, as before (0.1.158)
                if (!stillHere.isEmpty()) {
                    Component why = refusal(source, stillHere.get(0));
                    if (why != null) source.sendFailure(why);
                    else deliverHere(source, stillHere, message);
                    return;
                }
                source.sendFailure(Component.translatable("argument.entity.notfound.player"));
            });
            return 1;
        }
        List<ServerPlayer> targets = new ArrayList<>();
        for (ServerPlayer p : found) {
            Component why = refusal(source, p);
            if (why != null) source.sendFailure(why);
            else targets.add(p);
        }
        if (targets.isEmpty()) return 0;
        MessageArgument.resolveChatMessage(ctx, "message", message -> deliverHere(source, targets, message));
        return targets.size();
    }

    /**
     * Whispers {@code message} to {@code target} on this server as {@code /msg} does: the handlers' refusal first
     * (told to the sender), then the signed message to both, then {@link Handler#delivered}. Returns whether it went.
     */
    public static boolean whisper(CommandSourceStack source, ServerPlayer target, PlayerChatMessage message) {
        Component why = refusal(source, target);
        if (why != null) {
            source.sendFailure(why);
            return false;
        }
        deliverHere(source, List.of(target), message);
        return true;
    }

    @Nullable
    private static Component refusal(CommandSourceStack source, ServerPlayer target) {
        for (Entry e : HANDLERS) {
            try {
                Component why = e.handler.refuse(source, target);
                if (why != null) return why;
            } catch (RuntimeException ex) {
                Camafy.LOGGER.warn("[Camafy] private message handler {} failed: {}", e.id, ex.toString());
            }
        }
        return null;
    }

    /** Vanilla's delivery ({@code MsgCommand.sendMessage}), then the handlers hear of it. */
    private static void deliverHere(CommandSourceStack source, Collection<ServerPlayer> targets, PlayerChatMessage typed) {
        // 0.1.134: the chat formatter's content (colour codes the sender may use); the handlers hear the same message
        PlayerChatMessage message = LocalChat.shownContent(source.getPlayer(), typed);
        ChatType.Bound vanillaIncoming = ChatType.bind(ChatType.MSG_COMMAND_INCOMING, source);
        OutgoingChatMessage outgoing = OutgoingChatMessage.create(message);
        boolean filtered = false;
        for (ServerPlayer target : targets) {
            // 0.1.161: a handler may lay the two lines out its own way
            ChatType.Bound out = layout(source, target, true, ChatType.bind(ChatType.MSG_COMMAND_OUTGOING, source).withTargetName(target.getDisplayName()));
            ChatType.Bound incoming = layout(source, target, false, vanillaIncoming);
            source.sendChatMessage(outgoing, false, out);
            boolean filter = source.shouldFilterMessageTo(target);
            target.sendChatMessage(outgoing, filter, incoming);
            filtered |= filter && message.isFullyFiltered();
            for (Entry e : HANDLERS) {
                try {
                    e.handler.delivered(source, target, message);
                } catch (RuntimeException ex) {
                    Camafy.LOGGER.warn("[Camafy] private message handler {} failed: {}", e.id, ex.toString());
                }
            }
        }
        if (filtered) source.sendSystemMessage(PlayerList.CHAT_FILTERED_FULL);
    }

    /** The first handler's layout for one side of a whisper, else the game's own (0.1.161). */
    private static ChatType.Bound layout(CommandSourceStack source, ServerPlayer target, boolean sent, ChatType.Bound vanilla) {
        for (Entry e : HANDLERS) {
            try {
                ChatType.Bound b = e.handler.layout(source, target, sent, vanilla);
                if (b != null) return b;
            } catch (RuntimeException ex) {
                Camafy.LOGGER.warn("[Camafy] private message handler {} failed: {}", e.id, ex.toString());
            }
        }
        return vanilla;
    }

    /** Whether {@code player} is leaving this server by a transfer whose switch was sent (0.1.158, {@code ServerNetwork.departures}). */
    private static boolean leaving(ServerPlayer player) {
        return net.camacraft.camafy.servers.ServerNetwork.departure(player.getUUID()) != null;
    }

    /** The target as typed when it is a plain player name, else null. */
    @Nullable
    static String typedName(CommandContext<CommandSourceStack> ctx) {
        for (ParsedCommandNode<CommandSourceStack> n : ctx.getNodes()) {
            if (n.getNode() instanceof ArgumentCommandNode<?, ?> a && "targets".equals(a.getName())) {
                String s = n.getRange().get(ctx.getInput()).trim();
                return NAME.matcher(s).matches() ? s : null;
            }
        }
        return null;
    }

    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder b) {
        Suggestions here;
        try {
            here = EntityArgument.players().listSuggestions(ctx, b).getNow(Suggestions.empty().join());
        } catch (RuntimeException e) {
            here = Suggestions.empty().join();
        }
        Set<String> more = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (Entry e : HANDLERS) {
            try {
                more.addAll(e.handler.names(ctx.getSource()));
            } catch (RuntimeException ex) {
                Camafy.LOGGER.warn("[Camafy] private message handler {} failed: {}", e.id, ex.toString());
            }
        }
        if (more.isEmpty()) return CompletableFuture.completedFuture(here);
        SuggestionsBuilder extra = b.createOffset(b.getStart());
        String typed = b.getRemaining().toLowerCase(Locale.ROOT);
        for (String n : more) if (n.toLowerCase(Locale.ROOT).startsWith(typed)) extra.suggest(n);
        return CompletableFuture.completedFuture(Suggestions.merge(b.getInput(), List.of(here, extra.build())));
    }
}
