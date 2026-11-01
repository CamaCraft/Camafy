package net.camacraft.camafy.compat.voicechat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.compat.vs.Ships;
import net.camacraft.camafy.team.Team;
import net.camacraft.camafy.team.TeamKind;
import net.camacraft.camafy.team.Teams;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Team voice over Simple Voice Chat: the server half that needs no Simple Voice Chat class (the plugin itself is
 * {@code compat.voicechat.impl.CamafyVoicePlugin}, which only Simple Voice Chat loads). Since 0.1.65.
 *
 * <p>Simple Voice Chat handles microphone packets on its own thread, while teams ({@link Teams}) and positions are
 * server-thread things. So the end of every server tick publishes a snapshot of every online player ({@link
 * VoiceRouting.Member}: dimension, world position through the ship transform, the team that counts, refreshed every
 * half second and at once when a provider reports a change), and the plugin routes each packet against the latest
 * snapshot ({@link VoiceRouting#route}).
 *
 * <p>A packet is team voice when the speaker's client marked it ({@link #TEAM_MARK} in the packet's sequence number:
 * Camafy's client sets it while the team key is held or toggled on, and only after the server said team voice runs
 * here), or when the speaker turned it on with {@code /teamvoice on} (for a client without Camafy's client part, with
 * Simple Voice Chat's own push to talk). The mark travels in the packet itself, so the first and last packets at a
 * key's edges can't overtake a separate key message and reach the people nearby.
 */
public final class TeamVoice {
    /**
     * Set in a microphone packet's sequence number by Camafy's client for team voice. Simple Voice Chat's server passes
     * the number through untouched, and Camafy takes the bit out again before anything is sent on: listeners never see it.
     */
    public static final long TEAM_MARK = 1L << 62;

    private static volatile Map<UUID, VoiceRouting.Member> members = Map.of();
    /** Team key -> the players its provider lists as its online members (refreshed with the teams; server thread writes). */
    private static volatile Map<String, Set<UUID>> listeners = Map.of();
    private static final Set<UUID> COMMAND_TEAM = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Boolean> CLIENT_TEAM = new ConcurrentHashMap<>();
    /** The team each player had at the last refresh (server thread). */
    private static final Map<UUID, Optional<Team>> TEAMS = new HashMap<>();
    /** What was last sent to each Camafy client (server thread). */
    private static final Map<UUID, VoiceNet.State> SENT = new HashMap<>();
    private static final Set<UUID> CHANGED = ConcurrentHashMap.newKeySet();
    private static boolean loaded;
    private static int ticks;
    private static volatile boolean pluginRunning;

    /** Set by the plugin: takes players out of Simple Voice Chat groups (server thread). */
    public static volatile Runnable groupSweeper;

    /** Counters for logs and the harness. */
    public static final class Stats {
        public final AtomicLong packets = new AtomicLong();
        public final AtomicLong teamPackets = new AtomicLong();
        public final AtomicLong routed = new AtomicLong();
        public final AtomicLong dropped = new AtomicLong();
        public final AtomicLong eliminated = new AtomicLong();
        public final AtomicLong markedWhileOff = new AtomicLong();
        public final AtomicLong sent = new AtomicLong();
        public final AtomicLong groupsRefused = new AtomicLong();
        public final AtomicLong groupsLeft = new AtomicLong();
        public volatile String lastDecision = "";
    }

    public static final Stats STATS = new Stats();

    private TeamVoice() {}

    /** Called once from Camafy's constructor; does nothing without Simple Voice Chat. */
    public static void init(IEventBus forge) {
        if (!ModList.get().isLoaded("voicechat")) return;
        loaded = true;
        VoiceNet.register();
        forge.addListener(TeamVoice::onServerTick);
        forge.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) CHANGED.add(p.getUUID());
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            UUID id = e.getEntity().getUUID();
            COMMAND_TEAM.remove(id);
            CLIENT_TEAM.remove(id);
            TEAMS.remove(id);
            SENT.remove(id);
        });
        forge.addListener((RegisterCommandsEvent e) -> registerCommand(e.getDispatcher()));
        Teams.listen(p -> CHANGED.add(p.getUUID()));
        CamafyCommands.add("teamvoice", "team voice (Simple Voice Chat): on, off, status; the key does the same");
    }

    /** Whether Simple Voice Chat is installed here and the module loaded. */
    public static boolean loaded() {
        return loaded;
    }

    /** Whether team voice runs right now: the module loaded, Camafy's plugin started and {@code voice.teamVoice} on. */
    public static boolean enabled() {
        return loaded && pluginRunning && VoiceConfig.teamVoice();
    }

    /** Called by the plugin when Simple Voice Chat's server starts and stops. */
    public static void pluginRunning(boolean running) {
        pluginRunning = running;
        CHANGED.addAll(members.keySet());
    }

    /** The latest snapshot of one player, or null. Any thread. */
    @Nullable
    public static VoiceRouting.Member member(UUID id) {
        return members.get(id);
    }

    /** The latest snapshot of every online player. Any thread. */
    public static Collection<VoiceRouting.Member> members() {
        return members.values();
    }

    /** The routing settings as configured now (Simple Voice Chat's distances are passed in by the plugin). */
    public static VoiceRouting.Settings settings(double talk, double whisper) {
        return new VoiceRouting.Settings(VoiceConfig.factionRange(), talk, whisper, VoiceConfig.eliminatedApart());
    }

    /** Whether {@code /teamvoice on} holds this player in team mode. Any thread. */
    public static boolean commandTeam(UUID id) {
        return COMMAND_TEAM.contains(id);
    }

    /** Whether this player's client last said its key had team voice on (diagnostics only). */
    public static boolean clientTeam(UUID id) {
        return CLIENT_TEAM.getOrDefault(id, false);
    }

    /** Turns {@code /teamvoice} mode on or off for a player (the command, or a harness). Server thread. */
    public static void setCommandTeam(ServerPlayer player, boolean on) {
        if (on) COMMAND_TEAM.add(player.getUUID());
        else COMMAND_TEAM.remove(player.getUUID());
        CHANGED.add(player.getUUID());
    }

    static void onClientMode(ServerPlayer player, boolean team) {
        CLIENT_TEAM.put(player.getUUID(), team);
        if (!team && COMMAND_TEAM.remove(player.getUUID())) CHANGED.add(player.getUUID());
    }

    /** A player tried to make or join a Simple Voice Chat group and was refused (any thread). */
    public static void tellGroupsRefused(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) {
                p.displayClientMessage(Component.literal("Voice chat groups are the server's here: your team is your group. "
                        + "Hold the team voice key, or use /teamvoice, to talk to your team.").withStyle(ChatFormatting.YELLOW), false);
            }
        });
    }

    private static void onServerTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        ticks++;
        boolean refresh = ticks % 10 == 0;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        Map<UUID, VoiceRouting.Member> next = new HashMap<>(players.size() * 2);
        boolean on = enabled();
        boolean anyChanged = false;
        for (ServerPlayer p : players) {
            UUID id = p.getUUID();
            boolean changed = CHANGED.remove(id);
            Optional<Team> team = TEAMS.get(id);
            if (team == null || refresh || changed) {
                Optional<Team> now = Optional.ofNullable(Teams.of(p));
                if (team != null && !team.equals(now)) changed = true;
                team = now;
                TEAMS.put(id, team);
            }
            anyChanged |= changed;
            Team t = team.orElse(null);
            next.put(id, memberOf(p, t));
            if (changed || refresh) sendState(p, on, t);
        }
        members = Map.copyOf(next);
        if (refresh || anyChanged) refreshListeners(server);
        if (on && ticks % 100 == 0 && VoiceConfig.blockPlayerGroups()) {
            Runnable sweep = groupSweeper;
            if (sweep != null) sweep.run();
        }
    }

    /** Every team that counts for someone online, with the members its provider lists (eliminated players of a match team). */
    private static void refreshListeners(MinecraftServer server) {
        Map<String, Team> seen = new HashMap<>();
        for (Optional<Team> t : TEAMS.values()) t.ifPresent(team -> seen.put(team.key(), team));
        Map<String, Set<UUID>> next = new HashMap<>();
        for (Map.Entry<String, Team> e : seen.entrySet()) {
            Set<UUID> ids = new java.util.HashSet<>();
            for (ServerPlayer p : Teams.onlineMembers(server, e.getValue())) ids.add(p.getUUID());
            next.put(e.getKey(), Set.copyOf(ids));
        }
        listeners = Map.copyOf(next);
    }

    /** The players a team's provider lists as its members, by team key (latest snapshot), or an empty set. Any thread. */
    public static Set<UUID> listenersOf(String teamKey) {
        return listeners.getOrDefault(teamKey, Set.of());
    }

    /**
     * How the router sees a player: their dimension and world position (a position in a ship's shipyard taken through
     * the ship's transform: a player standing or seated on a ship counts where the ship is) and their team.
     */
    public static VoiceRouting.Member memberOf(ServerPlayer p, @Nullable Team t) {
        Vec3 world = Ships.toWorld(p.level(), p.position());
        return new VoiceRouting.Member(p.getUUID(), p.level().dimension().location().toString(), world.x, world.y, world.z,
                t == null ? null : t.key(), t == null ? null : t.kind());
    }

    private static void sendState(ServerPlayer p, boolean on, @Nullable Team t) {
        if (!VoiceNet.CHANNEL.hasChannel(p)) return;
        VoiceNet.State state = new VoiceNet.State(on, COMMAND_TEAM.contains(p.getUUID()), t != null,
                t == null ? Component.empty() : t.name(), t == null ? 0xFFFFFF : t.colour(), t == null ? -1 : t.kind().ordinal(),
                t == null ? 0f : reach(t.kind()));
        if (state.equals(SENT.get(p.getUUID()))) return;
        SENT.put(p.getUUID(), state);
        VoiceNet.CHANNEL.toPlayer(p, state);
    }

    /** How far a team of this kind is heard, 0 for anywhere. */
    private static float reach(TeamKind kind) {
        return kind == TeamKind.FACTION ? (float) VoiceConfig.factionRange() : 0f;
    }

    // ---- /teamvoice -----------------------------------------------------------------------------------------------

    private static void registerCommand(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("teamvoice")
                .executes(ctx -> set(ctx, null))
                .then(Commands.literal("on").executes(ctx -> set(ctx, true)))
                .then(Commands.literal("off").executes(ctx -> set(ctx, false)))
                .then(Commands.literal("status").executes(TeamVoice::status)));
    }

    private static int set(CommandContext<CommandSourceStack> ctx, @Nullable Boolean on) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (!enabled()) {
            ctx.getSource().sendFailure(Component.literal("Team voice isn't running on this server."));
            return 0;
        }
        boolean now = on != null ? on : !COMMAND_TEAM.contains(player.getUUID());
        setCommandTeam(player, now);
        Team t = Teams.of(player);
        if (now) {
            ctx.getSource().sendSuccess(() -> Component.literal("Team voice on: ").withStyle(ChatFormatting.GREEN)
                    .append(t == null ? Component.literal("you have no team, so nobody hears you").withStyle(ChatFormatting.GRAY)
                            : Component.literal("talking to ").append(t.name()).append(" (" + reachText(t.kind()) + ")"))
                    .append(Component.literal(". /teamvoice off to talk to the people near you again.").withStyle(ChatFormatting.GRAY)), false);
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal("Team voice off: the people near you hear you again.")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        return now ? 1 : 0;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        Team t = Teams.of(player);
        VoiceRouting.Member me = members.get(player.getUUID());
        int inReach = 0;
        if (me != null && t != null) {
            VoiceRouting.Decision d = VoiceRouting.route(me, true, false, members.values(), settings(48, 24), TeamVoice::listenersOf);
            inReach = d.receivers().size();
        }
        final int heard = inReach;
        String mode = COMMAND_TEAM.contains(player.getUUID()) ? "on (/teamvoice)" : clientTeam(player.getUUID()) ? "on (key)" : "off";
        ctx.getSource().sendSuccess(() -> Component.literal("Team voice " + (enabled() ? "runs here" : "is off on this server")
                + "; yours is " + mode + ". Team: ").append(t == null ? Component.literal("none") : t.name())
                .append(t == null ? Component.empty() : Component.literal(" (" + reachText(t.kind()) + ", " + heard + " in reach now)")), false);
        return heard;
    }

    private static String reachText(TeamKind kind) {
        return switch (kind) {
            case FACTION -> "members within " + (int) VoiceConfig.factionRange() + " blocks";
            case MATCH_SPECTATORS -> "the other eliminated players";
            default -> "anywhere on the server";
        };
    }

    /** For the harness: a player's latest snapshot as text. */
    public static String describe(UUID id) {
        VoiceRouting.Member m = members.get(id);
        return Objects.toString(m);
    }
}
