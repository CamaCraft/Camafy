package net.camacraft.camafy.chat;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.camacraft.camafy.team.Teams;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.OutgoingChatMessage;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.LiteralContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Local text chat (0.1.65): who gets a player's chat message. Every player chat message vanilla is about to broadcast
 * ({@code PlayerList.broadcastChatMessage}, after Forge's {@code ServerChatEvent}) comes here first
 * ({@code mixin.chat.PlayerListChatMixin}):
 * <ol>
 *   <li>the registered {@link ChatRouter}s, highest priority first (Game Start: players in an isolated match, party
 *       chat), even with local chat off; the first that answers owns the message;</li>
 *   <li>with {@code [chat] localChat} on, Camafy's {@link ChatChannel}s: the channel a prefix names for that one
 *       message, else the one the player picked with {@code /ch}; a match's eliminated players and spectators always
 *       chat among themselves;</li>
 *   <li>with it off, vanilla's broadcast, without the players a router keeps the sender away from.</li>
 * </ol>
 * Delivery is vanilla's own loop over the chosen players: the {@link PlayerChatMessage} goes to each with
 * {@code ServerPlayer.sendChatMessage}, still signed (a prefix is taken off as unsigned content over the signed text,
 * as a chat decorator does), so chat reporting and Chat Heads keep working and a vanilla client chats as usual. The tag
 * rides on vanilla's {@code team_msg_command_incoming} chat type ({@code "%s <%s> %s"}, the tag in its target slot),
 * which every client knows. Distances are in the world (a player on a Valkyrien Skies ship counts where the ship is,
 * {@link Ships#toWorld}) and only within one world. {@code /me} reaches talk range, an advancement's chat line goes only
 * to players in talk range ({@code advancementsNearby}); deaths, joins, leaves, {@code /say}, {@code /msg},
 * {@code /tell} and {@code /teammsg} stay vanilla's. {@code -Dcamafy.chatRouting=false} leaves the mixins out (Game
 * Start then routes its own chat as before). Server thread only.
 */
public final class LocalChat {
    private record Entry(ResourceLocation id, int priority, ChatRouter router) {}

    /** One message as Camafy delivered (or refused) it: for the pack harness and {@code /ch debug}. */
    public record Delivered(String kind, String sender, String channel, String label, List<String> recipients, String text,
                            @Nullable String refusal, long millis) {}

    /** What {@link #select} decided for one message on Camafy's channels. */
    public record Selection(ChatChannel channel, List<ServerPlayer> recipients, @Nullable Component tag,
                            @Nullable Component refusal, boolean resetToTalk) {}

    private static final String CHANNEL_KEY = "camafy:chat_channel";
    private static final List<Entry> ROUTERS = new CopyOnWriteArrayList<>();
    private static final Map<UUID, Long> SHOUT_READY_AT = new ConcurrentHashMap<>();
    private static final Deque<Delivered> RECENT = new ConcurrentLinkedDeque<>();
    private static final int RECENT_MAX = 64;
    private static final ThreadLocal<ServerPlayer> ANNOUNCING = new ThreadLocal<>();
    private static final ResourceKey<ChatType> TAGGED = ChatType.TEAM_MSG_COMMAND_INCOMING;
    private static volatile Boolean mixinPresent;

    private LocalChat() {}

    /** Called once from Camafy's constructor. */
    public static void init(IEventBus forge) {
        CamafyCommands.add("ch", "chat channels: /ch <channel> to talk there, /ch <channel> <text> for one line, hide/show, cycle");
        forge.addListener((RegisterCommandsEvent e) -> ChatCommand.register(e.getDispatcher()));
        // 0.1.152: the [chat] shortcuts after every other mod's commands, so a name one of them has is shared, not lost
        forge.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, (RegisterCommandsEvent e) -> ChatCommand.registerShortcuts(e.getDispatcher()));
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> SHOUT_READY_AT.remove(e.getEntity().getUUID()));
        Teams.listen(LocalChat::teamsChanged);
        ChatChannels.registerNodes(); // 0.1.152: camafy.channel.<id>.send|read
        ChatTabs.init(forge);          // 0.1.152: a history per channel on clients, once a mod turns it on
        PrivateMessages.init(forge); // 0.1.123: /msg with room for whispers to other servers and ignore lists
    }

    // ---- routers ----------------------------------------------------------------------------------------------------

    /** Registers (or replaces, for the same id) a router; a higher priority is asked first. */
    public static void registerRouter(ResourceLocation id, int priority, ChatRouter router) {
        ROUTERS.removeIf(e -> e.id.equals(id));
        ROUTERS.add(new Entry(id, priority, router));
        ROUTERS.sort(Comparator.comparingInt((Entry e) -> e.priority).reversed());
    }

    public static void unregisterRouter(ResourceLocation id) {
        ROUTERS.removeIf(e -> e.id.equals(id));
    }

    // ---- the formatter (0.1.134) -------------------------------------------------------------------------------------

    private static volatile ChatFormatter formatter;

    /**
     * Sets (or with null takes away) the mod that lays chat lines out ({@link ChatFormatter}): one per server, a later
     * one replaces an earlier one. With one set, plain public chat is delivered by Camafy too (to everyone who may
     * hear it), so its lines take the formatter's layout.
     */
    public static void setFormatter(ResourceLocation id, @Nullable ChatFormatter f) {
        formatter = f;
        Camafy.LOGGER.info("[Camafy] chat lines are laid out by {}", f == null ? "nobody (vanilla's layout)" : id);
    }

    /** Whether a mod lays chat lines out. */
    public static boolean hasFormatter() {
        return formatter != null;
    }

    /** A command's message as the formatter shows it ({@link ChatFormatter#content}); the message itself without one. */
    public static PlayerChatMessage shownContent(@Nullable ServerPlayer sender, PlayerChatMessage message) {
        ChatFormatter f = formatter;
        if (f == null || message == null) return message;
        try {
            PlayerChatMessage m = f.content(sender, message);
            return m == null ? message : m;
        } catch (Throwable t) {
            LogOnce.error(Camafy.LOGGER, "camafy-chat-formatter-content", "[Camafy] the chat formatter threw on a message's content; it is shown as typed (logged once)", t);
            return message;
        }
    }

    /** The formatter's bound for a line, or Camafy's own (the tag before the name) when there is none or it declines. */
    private static ChatType.Bound formatted(ServerPlayer sender, PlayerChatMessage message, ChatType.Bound bound,
                                            @Nullable Component tag, String channel) {
        ChatFormatter f = formatter;
        if (f != null) {
            try {
                ChatType.Bound b = f.format(sender, message, bound, tag, channel);
                if (b != null) return b;
            } catch (Throwable t) {
                LogOnce.error(Camafy.LOGGER, "camafy-chat-formatter", "[Camafy] the chat formatter threw; lines keep Camafy's layout (logged once)", t);
            }
        }
        return tagged(sender, bound, tag);
    }

    /**
     * Whether Camafy routes player chat at all: its mixin is in place and {@code -Dcamafy.chatRouting} isn't false.
     * A mod with chat rules of its own (Game Start) registers a {@link ChatRouter} while this is true and keeps its own
     * handling otherwise.
     */
    public static boolean routingActive() {
        if ("false".equals(System.getProperty("camafy.chatRouting"))) return false;
        // 0.1.110: the mixin is left out, without a warning, while neither patch that routes chat is on
        if (!net.camacraft.camafy.patch.Patches.isOn("local_chat") && !net.camacraft.camafy.patch.Patches.isOn("chat_routing")) return false;
        Boolean present = mixinPresent;
        if (present == null) {
            boolean found = false;
            try {
                for (var m : PlayerList.class.getDeclaredMethods()) {
                    if (m.getName().contains("camafy$chatPlayerBroadcast")) {
                        found = true;
                        break;
                    }
                }
            } catch (Throwable t) {
                found = false;
            }
            mixinPresent = present = found;
            if (!found) Camafy.LOGGER.warn("[Camafy] local chat's mixin isn't in PlayerList: player chat is vanilla's (and Game Start routes its own)");
        }
        return present;
    }

    // ---- channels picked ---------------------------------------------------------------------------------------------

    /**
     * The channel {@code player} picked with {@code /ch} (talk until they pick another; kept with the player). A channel
     * another mod adds ({@link ChatChannels.Extra}) reads as talk here: {@link #activeId} names it.
     */
    public static ChatChannel channelOf(ServerPlayer player) {
        ChatChannel c = ChatChannel.byId(player.getPersistentData().getString(CHANNEL_KEY));
        return c == null || !c.pickable() ? ChatChannel.TALK : c;
    }

    public static void setChannel(ServerPlayer player, ChatChannel channel) {
        if (channel == null || !channel.pickable() || channel == ChatChannel.TALK) player.getPersistentData().remove(CHANNEL_KEY);
        else player.getPersistentData().putString(CHANNEL_KEY, channel.id());
    }

    /**
     * The id of the channel {@code player} talks on (0.1.152): one of Camafy's ({@link #channelOf}) or one another mod
     * adds, while it is there for them (available, and they may talk on it); talk otherwise.
     */
    public static String activeId(ServerPlayer player) {
        String id = player.getPersistentData().getString(CHANNEL_KEY);
        if (!id.isEmpty() && ChatChannel.byId(id) == null) {
            ChatChannels.Extra x = ChatChannels.extra(id);
            if (x != null && x.available(player) && ChatChannels.maySend(player, x.id())) return x.id();
            return ChatChannel.TALK.id();
        }
        return channelOf(player).id();
    }

    /** Picks the channel {@code id} (Camafy's or an extra one) for {@code player}; talk for an unknown id. */
    public static void setActive(ServerPlayer player, String id) {
        ChatChannel c = ChatChannel.byId(id);
        if (c != null) setChannel(player, c);
        else if (ChatChannels.extra(id) != null) player.getPersistentData().putString(CHANNEL_KEY, ChatChannels.extra(id).id());
        else setChannel(player, ChatChannel.TALK);
        ChatTabs.refresh(player);
    }

    /** The tab the player's lines show in ({@link ChatTabs}): their channel's, talk for shout. */
    public static String activeTab(ServerPlayer player) {
        String id = activeId(player);
        ChatChannel c = ChatChannel.byId(id);
        if (c == null) return id;
        String tab = ChatChannels.tabOf(c);
        return tab == null ? "talk" : tab;
    }

    /**
     * The team {@link ChatChannel#TEAM} reaches for {@code player}: their running match's team, else their party (only
     * while no mod adds a party channel of its own: CamaCraft Social's {@code party} reaches the party on every server).
     */
    @Nullable
    public static Team teamChannelTeam(ServerPlayer player) {
        Team t = Teams.of(player, TeamKind.MATCH_TEAM);
        if (t != null || ChatChannels.extra("party") != null) return t;
        return Teams.of(player, TeamKind.PARTY);
    }

    /** Whether {@code player} could use {@code channel} right now (has a faction, a team). */
    public static boolean available(ServerPlayer player, ChatChannel channel) {
        return switch (channel) {
            case TALK, SHOUT -> true;
            case FACTION -> Teams.of(player, TeamKind.FACTION) != null;
            case TEAM -> teamChannelTeam(player) != null;
            case SPECTATORS -> false;
        };
    }

    private static void teamsChanged(ServerPlayer player) {
        ChatTabs.channelsChanged(player); // 0.1.152: /ch, the shortcuts and the tabs follow a party or team change at once
        ChatChannel picked = channelOf(player);
        if (picked == ChatChannel.TALK || picked == ChatChannel.SHOUT || available(player, picked)) return;
        setChannel(player, ChatChannel.TALK);
        ChatTabs.refresh(player);
        if (ChatConfig.localChat()) {
            player.sendSystemMessage(Component.translatableWithFallback("camafy.chat.reset",
                    "Your chat channel %s is gone: you now talk to players nearby.", picked.displayName()).withStyle(s -> s.withColor(0xAAAAAA)));
        }
    }

    // ---- prefixes ---------------------------------------------------------------------------------------------------

    /** A message with its channel prefix taken off: {@code channel} null when it had none. */
    public record Parsed(@Nullable ChatChannel channel, String text, int cut) {}

    private static final ChatChannel[] PREFIXED = {ChatChannel.SHOUT, ChatChannel.FACTION, ChatChannel.TEAM, ChatChannel.TALK};

    /**
     * The channel a message's prefix names, and the message without it. A prefix counts only when something follows it
     * that doesn't start with the prefix's own character ("..." and "!!!" stay plain), and a longer prefix wins.
     */
    public static Parsed parse(String raw) {
        if (raw == null) return new Parsed(null, "", 0);
        ChatChannel best = null;
        String bestPrefix = "";
        for (ChatChannel c : PREFIXED) {
            String p = ChatConfig.prefix(c);
            if (p == null || p.isEmpty() || !raw.startsWith(p) || p.length() <= bestPrefix.length()) continue;
            String rest = raw.substring(p.length());
            if (rest.isBlank() || rest.charAt(0) == p.charAt(0)) continue;
            best = c;
            bestPrefix = p;
        }
        if (best == null) return new Parsed(null, raw, 0);
        String rest = raw.substring(bestPrefix.length()).stripLeading();
        return new Parsed(best, rest, raw.length() - rest.length());
    }

    // ---- recipients -------------------------------------------------------------------------------------------------

    /** {@code player}'s position in the world: a shipyard position goes through its ship ({@link Ships#toWorld}). */
    public static Vec3 worldPos(ServerPlayer player) {
        return Ships.toWorld(player.level(), player.position());
    }

    /** Whether {@code b} is within {@code range} blocks of {@code a}, in the same world, measured in world coordinates. */
    public static boolean within(ServerPlayer a, ServerPlayer b, double range) {
        if (a.level() != b.level()) return false;
        return worldPos(a).distanceToSqr(worldPos(b)) <= range * range;
    }

    /** Whether every router lets {@code listener} get {@code sender}'s message on Camafy's channels. */
    public static boolean mayHear(ServerPlayer sender, ServerPlayer listener) {
        if (listener == sender) return true;
        for (Entry e : ROUTERS) {
            try {
                if (!e.router.mayHear(sender, listener)) return false;
            } catch (Throwable t) {
                LogOnce.error(Camafy.LOGGER, "camafy-chat-router-" + e.id + "-mayHear",
                        "[Camafy] chat router {} threw in mayHear; it is skipped (logged once)", e.id, t);
            }
        }
        return true;
    }

    /**
     * Whether every router lets {@code listener} get a line relayed from {@code sender} on another server
     * ({@link ChatRouter#mayHearRelayed}): a network channel's line, delivered by the mod that relays it. (0.1.125)
     */
    public static boolean mayHearRelayed(UUID sender, String senderName, ServerPlayer listener, String channel) {
        for (Entry e : ROUTERS) {
            try {
                if (!e.router.mayHearRelayed(sender, senderName, listener, channel)) return false;
            } catch (Throwable t) {
                LogOnce.error(Camafy.LOGGER, "camafy-chat-router-" + e.id + "-mayHearRelayed",
                        "[Camafy] chat router {} threw in mayHearRelayed; it is skipped (logged once)", e.id, t);
            }
        }
        return true;
    }

    /**
     * Who gets {@code sender}'s message on {@code channel} among {@code candidates} (the server's players), and its tag;
     * or why it goes nowhere. The sender is always among the recipients. Changes nothing (the shout cooldown is read,
     * not started). A spectator's message goes to the spectators whatever channel it asked for.
     */
    public static Selection select(ServerPlayer sender, ChatChannel channel, boolean prefixed, Collection<ServerPlayer> candidates) {
        Team counting = Teams.of(sender);
        if (counting != null && counting.kind() == TeamKind.MATCH_SPECTATORS) {
            return team(sender, ChatChannel.SPECTATORS, counting, candidates);
        }
        switch (channel) {
            case SHOUT -> {
                long wait = shoutWaitMillis(sender);
                if (wait > 0) {
                    return refused(channel, Component.translatableWithFallback("camafy.chat.shout_wait",
                            "You can shout again in %s s: that message wasn't sent.", (wait + 999) / 1000), false);
                }
                return near(sender, channel, ChatConfig.shoutRange(), candidates);
            }
            case FACTION -> {
                Team f = Teams.of(sender, TeamKind.FACTION);
                if (f == null) {
                    return refused(channel, Component.translatableWithFallback("camafy.chat.no_faction",
                            "You're in no faction: that message wasn't sent."), !prefixed);
                }
                return team(sender, channel, f, candidates);
            }
            case TEAM -> {
                Team t = teamChannelTeam(sender);
                if (t == null) {
                    return refused(channel, Component.translatableWithFallback("camafy.chat.no_team",
                            "You're in no team or party: that message wasn't sent."), !prefixed);
                }
                return team(sender, channel, t, candidates);
            }
            default -> {
                return near(sender, ChatChannel.TALK, ChatConfig.talkRange(), candidates);
            }
        }
    }

    private static Selection near(ServerPlayer sender, ChatChannel channel, double range, Collection<ServerPlayer> candidates) {
        List<ServerPlayer> out = new ArrayList<>();
        out.add(sender);
        for (ServerPlayer p : candidates) {
            if (p == sender) continue; // every listed player, as vanilla's broadcast (a player mid dimension change too)
            // a match's spectators hear the living nearby, as anyone does; only their own chat stays among them
            if (within(sender, p, range) && mayHear(sender, p) && ChatChannels.mayRead(p, channel.id())) out.add(p);
        }
        return new Selection(channel, out, tag(channel, null), null, false);
    }

    private static Selection team(ServerPlayer sender, ChatChannel channel, Team team, Collection<ServerPlayer> candidates) {
        Set<ServerPlayer> members = new LinkedHashSet<>(Teams.onlineMembers(sender.server, team));
        List<ServerPlayer> out = new ArrayList<>();
        out.add(sender);
        for (ServerPlayer p : candidates) {
            if (p == sender || !members.contains(p)) continue;
            if (mayHear(sender, p) && ChatChannels.mayRead(p, channel.id())) out.add(p);
        }
        return new Selection(channel, out, tag(channel, team), null, false);
    }

    private static Selection refused(ChatChannel channel, Component why, boolean resetToTalk) {
        return new Selection(channel, List.of(), null, why, resetToTalk);
    }

    /** The coloured tag for a channel ("[Talk]"), the team's colour for faction and team; null with tags off. */
    @Nullable
    public static Component tag(ChatChannel channel, @Nullable Team team) {
        if (!ChatConfig.channelTags()) return null;
        MutableComponent label = Component.translatableWithFallback("camafy.chat.channel." + channel.id(), channel.label());
        MutableComponent tag = Component.literal("[").append(label).append("]");
        if (team != null && team.colour() != 0 && (channel == ChatChannel.FACTION || channel == ChatChannel.TEAM)) {
            return tag.withStyle(s -> s.withColor(TextColor.fromRgb(team.colour() & 0xFFFFFF)));
        }
        return tag.withStyle(channel.colour());
    }

    private static long shoutWaitMillis(ServerPlayer sender) {
        Long ready = SHOUT_READY_AT.get(sender.getUUID());
        return ready == null ? 0 : Math.max(0, ready - Util.getMillis());
    }

    // ---- the mixin's entry points -----------------------------------------------------------------------------------

    /** A player's chat message vanilla is about to send to everyone; true when Camafy delivered (or refused) it. */
    public static boolean onPlayerChat(PlayerList list, PlayerChatMessage message, ServerPlayer sender, ChatType.Bound bound) {
        if (!routingActive() || sender == null) return false;
        try {
            return routePlayerChat(list, message, sender, bound);
        } catch (Throwable t) {
            // 0.1.143: a message that failed on its way is dropped, never handed to vanilla's broadcast: it may have been
            // meant for a few (talk range, a party, a faction, an isolated match), and everyone would have read it
            LogOnce.error(Camafy.LOGGER, "camafy-local-chat", "[Camafy] local chat failed on a message; it was not delivered (logged once)", t);
            try {
                sender.sendSystemMessage(Component.translatableWithFallback("camafy.chat.not_delivered",
                        "Your message wasn't delivered: the chat failed on it (the server's log says why).").withStyle(s -> s.withColor(0xFF5555)));
                record("refused", sender, "?", "failed", List.of(), message.signedContent(), Component.literal(String.valueOf(t)));
            } catch (Throwable ignored) {
                // nothing more to do for it
            }
            return true;
        }
    }

    /**
     * One line {@code sender} says on Camafy's channel {@code channel} with {@code /ch <channel> <text>} (0.1.152): routed
     * as a prefix would route it (the routers first, then the channel), still the signed message the command carried.
     */
    public static void sayOn(ServerPlayer sender, ChatChannel channel, PlayerChatMessage message) {
        PlayerList list = sender.server.getPlayerList();
        ChatType.Bound bound = ChatType.bind(ChatType.CHAT, sender);
        try {
            // local chat off: talk is everyone, as plain chat is then (vanilla's broadcast, through the mixin)
            if (!routePlayerChat(list, message, sender, bound, channel)) list.broadcastChatMessage(message, sender, bound);
        } catch (Throwable t) {
            LogOnce.error(Camafy.LOGGER, "camafy-local-chat-say", "[Camafy] local chat failed on a /ch line; it was not delivered (logged once)", t);
        }
    }

    private static boolean routePlayerChat(PlayerList list, PlayerChatMessage message, ServerPlayer sender, ChatType.Bound bound) {
        return routePlayerChat(list, message, sender, bound, null);
    }

    private static boolean routePlayerChat(PlayerList list, PlayerChatMessage message, ServerPlayer sender, ChatType.Bound bound,
                                           @Nullable ChatChannel forced) {
        String raw = message.signedContent();
        boolean local = ChatConfig.localChat();
        Parsed parsed = forced != null ? new Parsed(forced, raw, 0) : parse(raw);
        // 0.1.152: a channel another mod adds (CamaCraft Social's global, staff, party), picked with /ch
        String active = parsed.channel() == null ? activeId(sender) : null;
        ChatChannels.Extra extra = active == null ? null : ChatChannels.extra(active);
        ChatChannel channel = parsed.channel() != null ? parsed.channel() : local && extra == null ? channelOf(sender) : ChatChannel.TALK;
        ChatRequest request = new ChatRequest(sender, parsed.text(), channel, parsed.channel() != null, local);

        for (Entry e : ROUTERS) {
            ChatRoute route;
            try {
                route = e.router.route(request);
            } catch (Throwable t) {
                LogOnce.error(Camafy.LOGGER, "camafy-chat-router-" + e.id + "-route",
                        "[Camafy] chat router {} threw; it is skipped (logged once)", e.id, t);
                continue;
            }
            if (route == null) continue;
            if (route.refusal() != null) {
                sender.sendSystemMessage(route.refusal());
                record("refused", sender, channel.id(), e.id + ":" + route.label(), List.of(), parsed.text(), route.refusal());
                return true;
            }
            List<ServerPlayer> to = new ArrayList<>();
            to.add(sender);
            for (ServerPlayer p : route.recipients()) if (p != null && p != sender) to.add(p);
            PlayerChatMessage sent = withText(message, parsed, raw);
            // 0.1.152: a router that carries the channel asked for (Frontiers' faction line) files it under that channel's
            // tab; a router's own route (a match's team, its spectators, everyone) shows in every tab
            String tab = channel.id().equals(route.label()) || channel == ChatChannel.SHOUT && "shout".equals(route.label())
                    ? ChatChannels.tabOf(channel) : null;
            deliver(list, sent, sender, formatted(sender, sent, bound, route.tag(), String.valueOf(route.label())), to, null, tab);
            record("chat", sender, channel.id(), e.id + ":" + route.label(), to, parsed.text(), null);
            return true;
        }

        if (extra != null) {
            // 0.1.152: the line goes to the extra channel the sender talks on, delivered by its mod
            Component why = ChatChannels.maySend(sender, extra.id()) ? extra.refusal(sender)
                    : Component.translatableWithFallback("camafy.chat.no_send", "You can't talk in %s.", ChatChannels.displayName(extra.id()));
            if (why != null) {
                sender.sendSystemMessage(why.copy().withStyle(s -> s.getColor() == null ? s.withColor(0xFF5555) : s));
                record("refused", sender, extra.id(), extra.id(), List.of(), parsed.text(), why);
                return true;
            }
            extra.say(sender.createCommandSourceStack(), message);
            record("chat", sender, extra.id(), extra.id(), List.of(sender), parsed.text(), null);
            return true;
        }

        if (!local) {
            // vanilla's broadcast, without anyone a router keeps the sender from (an isolated match)
            if (ROUTERS.isEmpty() && formatter == null && !ChatTabs.enabled()) return false;
            List<ServerPlayer> to = new ArrayList<>();
            for (ServerPlayer p : list.getPlayers()) if (mayHear(sender, p)) to.add(p);
            // 0.1.134: a formatter's layout for plain public chat (its bound; vanilla's own when it declines)
            ChatType.Bound laidOut = formatter == null ? bound : formatted(sender, message, bound, null, "all");
            if (laidOut == bound && to.size() == list.getPlayers().size() && !ChatTabs.enabled()) return false;
            deliver(list, message, sender, laidOut, to, null, ChatChannels.tabOf(ChatChannel.TALK));
            record("chat", sender, "all", "vanilla-isolated", to, raw, null);
            return true;
        }

        Selection sel = select(sender, channel, parsed.channel() != null, list.getPlayers());
        if (sel.refusal() != null) {
            Component why = sel.refusal();
            if (sel.resetToTalk()) {
                setChannel(sender, ChatChannel.TALK);
                why = why.copy().append(Component.translatableWithFallback("camafy.chat.back_to_talk", " Your chat is back on talk."));
            }
            sender.sendSystemMessage(why.copy().withStyle(s -> s.withColor(0xFF5555)));
            record("refused", sender, sel.channel().id(), sel.channel().id(), List.of(), parsed.text(), why);
            return true;
        }
        if (sel.channel() == ChatChannel.SHOUT) {
            SHOUT_READY_AT.put(sender.getUUID(), Util.getMillis() + ChatConfig.shoutCooldownSeconds() * 1000L);
        }
        PlayerChatMessage shown = withText(message, parsed, raw);
        deliver(list, shown, sender, formatted(sender, shown, bound, sel.tag(), sel.channel().id()), sel.recipients(), null,
                ChatChannels.tabOf(sel.channel()));
        record("chat", sender, sel.channel().id(), sel.channel().id(), sel.recipients(), parsed.text(), null);
        if (sel.recipients().size() <= 1 && ChatConfig.tellWhenNobodyHears()
                && (sel.channel() == ChatChannel.TALK || sel.channel() == ChatChannel.SHOUT)) {
            int range = sel.channel() == ChatChannel.SHOUT ? ChatConfig.shoutRange() : ChatConfig.talkRange();
            sender.displayClientMessage(Component.translatableWithFallback("camafy.chat.nobody",
                    "Nobody within %s blocks heard that", range).withStyle(s -> s.withColor(0xAAAAAA)), true);
        }
        return true;
    }

    /** {@code /me} and {@code /say} by a command source; true when Camafy delivered it (a player's /me in talk range). */
    public static boolean onCommandChat(PlayerList list, PlayerChatMessage message, CommandSourceStack source, ChatType.Bound bound) {
        if (!routingActive() || !ChatConfig.localChat() || !ChatConfig.emotesNearby()) return false;
        ServerPlayer sender = source.getPlayer();
        if (sender == null) return false;
        try {
            Registry<ChatType> types = sender.server.registryAccess().registryOrThrow(Registries.CHAT_TYPE);
            ResourceLocation type = types.getKey(bound.chatType());
            if (type == null || !type.equals(ChatType.EMOTE_COMMAND.location())) return false; // /say stays server-wide
            Selection sel = select(sender, ChatChannel.TALK, false, list.getPlayers());
            if (sel.refusal() != null) return false;
            deliver(list, message, sender, bound, sel.recipients(), source, ChatChannels.tabOf(ChatChannel.TALK));
            record("emote", sender, sel.channel().id(), "me", sel.recipients(), message.signedContent(), null);
            return true;
        } catch (Throwable t) {
            LogOnce.error(Camafy.LOGGER, "camafy-local-chat-me", "[Camafy] local chat failed on a /me; vanilla sends it to everyone (logged once)", t);
            return false;
        }
    }

    /** Marks the advancement announcement {@code player} is about to make (null: done). */
    public static void announcingAdvancement(@Nullable ServerPlayer player) {
        if (player == null) ANNOUNCING.remove();
        else ANNOUNCING.set(player);
    }

    /** A system message vanilla sends to everyone; true when Camafy sent it only nearby (an advancement's line). */
    public static boolean onSystemBroadcast(PlayerList list, Component message, boolean overlay) {
        ServerPlayer earner = ANNOUNCING.get();
        if (earner == null || !routingActive() || !ChatConfig.localChat() || !ChatConfig.advancementsNearby()) return false;
        if (!(message.getContents() instanceof TranslatableContents t) || !t.getKey().startsWith("chat.type.advancement.")) return false;
        MinecraftServer server = earner.server;
        server.sendSystemMessage(message);
        List<ServerPlayer> to = new ArrayList<>();
        for (ServerPlayer p : list.getPlayers()) {
            if (p == earner || within(earner, p, ChatConfig.talkRange())) {
                p.sendSystemMessage(message, overlay);
                to.add(p);
            }
        }
        record("advancement", earner, ChatChannel.TALK.id(), "advancement", to, message.getString(), null);
        return true;
    }

    // ---- delivery ---------------------------------------------------------------------------------------------------

    private static ChatType.Bound tagged(ServerPlayer sender, ChatType.Bound bound, @Nullable Component tag) {
        if (tag == null) return bound;
        try {
            ChatType type = sender.server.registryAccess().registryOrThrow(Registries.CHAT_TYPE).getOrThrow(TAGGED);
            return new ChatType.Bound(type, bound.name(), tag);
        } catch (Throwable t) {
            LogOnce.warn(Camafy.LOGGER, "camafy-chat-tag-type", "[Camafy] no team message chat type for chat tags: {}", t.toString());
            return bound;
        }
    }

    /** The message with its prefix taken off as unsigned content (the signature still covers what was typed). */
    static PlayerChatMessage withText(PlayerChatMessage message, Parsed parsed, String raw) {
        if (parsed.channel() == null || parsed.cut() <= 0) return message;
        Component unsigned = message.unsignedContent();
        if (unsigned == null) return message.withUnsignedContent(Component.literal(parsed.text()));
        // a decorator changed it: take the prefix off its leading text when that is plain
        if (unsigned.getContents() instanceof LiteralContents lit && lit.text().startsWith(raw.substring(0, parsed.cut()))) {
            MutableComponent copy = Component.literal(lit.text().substring(parsed.cut())).setStyle(unsigned.getStyle());
            for (Component sibling : unsigned.getSiblings()) copy.append(sibling);
            return message.withUnsignedContent(copy);
        }
        return message;
    }

    /**
     * Vanilla's broadcast loop ({@code PlayerList.broadcastChatMessage}) over {@code recipients} only; {@code tab} marks
     * each line for the clients' per-channel chat ({@link ChatTabs}, null: shown in every tab).
     */
    private static void deliver(PlayerList list, PlayerChatMessage message, ServerPlayer sender, ChatType.Bound bound,
                                Collection<ServerPlayer> recipients, @Nullable CommandSourceStack source, @Nullable String tab) {
        boolean trusted = message.hasSignature() && !message.hasExpiredServer(Instant.now());
        list.getServer().logChatMessage(message.decoratedContent(), bound, trusted ? null : "Not Secure");
        OutgoingChatMessage outgoing = OutgoingChatMessage.create(message);
        Set<ServerPlayer> to = recipients instanceof Set<ServerPlayer> s ? s : new LinkedHashSet<>(recipients);
        boolean fullyFiltered = false;
        for (ServerPlayer p : list.getPlayers()) {
            if (!to.contains(p)) continue;
            boolean filter = source != null ? source.shouldFilterMessageTo(p) : sender.shouldFilterMessageTo(p);
            ChatTabs.tag(p, tab, message);
            p.sendChatMessage(outgoing, filter, bound);
            fullyFiltered |= filter && message.isFullyFiltered();
        }
        if (fullyFiltered) sender.sendSystemMessage(Component.translatable("chat.filtered_full"));
    }

    private static void record(String kind, ServerPlayer sender, String channel, String label, Collection<ServerPlayer> to,
                               String text, @Nullable Component refusal) {
        List<String> names = new ArrayList<>(to.size());
        for (ServerPlayer p : to) names.add(p.getGameProfile().getName());
        RECENT.addLast(new Delivered(kind, sender.getGameProfile().getName(), channel, label, names, text,
                refusal == null ? null : refusal.getString(), Util.getMillis()));
        while (RECENT.size() > RECENT_MAX) RECENT.pollFirst();
    }

    /**
     * The players on this server a line of {@code sender}'s would reach on the channel they talk on (0.1.152; the sender
     * first): talk or shout range, their faction or team, an extra channel's readers here; everyone who may hear them
     * while local chat is off. For things a player shows in chat ({@link ChatShares}).
     */
    public static List<ServerPlayer> recipientsOf(ServerPlayer sender) {
        List<ServerPlayer> players = sender.server.getPlayerList().getPlayers();
        ChatChannels.Extra extra = ChatChannels.extra(activeId(sender));
        List<ServerPlayer> out = new ArrayList<>();
        out.add(sender);
        if (extra != null) {
            for (ServerPlayer p : extra.recipients(sender)) if (p != null && p != sender && mayHear(sender, p)) out.add(p);
            return out;
        }
        if (!ChatConfig.localChat()) {
            for (ServerPlayer p : players) if (p != sender && mayHear(sender, p)) out.add(p);
            return out;
        }
        ChatChannel c = channelOf(sender);
        Selection sel = c == ChatChannel.SHOUT ? near(sender, ChatChannel.SHOUT, ChatConfig.shoutRange(), players)
                : select(sender, c, false, players);
        return sel.refusal() != null ? out : sel.recipients();
    }

    /** Records an item shown in chat (for {@code /ch debug} and the harness). */
    static void recordShare(ServerPlayer sender, String tab, Collection<ServerPlayer> to) {
        record("share", sender, tab, "share", to, "", null);
    }

    /** The last messages Camafy delivered or refused, oldest first (at most 64). */
    public static List<Delivered> recent() {
        return new ArrayList<>(RECENT);
    }

    /** Forgets every shout cooldown (tests). */
    public static void resetCooldowns() {
        SHOUT_READY_AT.clear();
    }
}
