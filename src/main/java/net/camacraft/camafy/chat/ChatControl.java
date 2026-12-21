package net.camacraft.camafy.chat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.announce.Announcement;
import net.camacraft.camafy.announce.Announcements;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.network.NetworkEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Staff control over a server's chat (0.1.143, patch {@code chat_control}): {@code /chat clear [players]} empties
 * players' chat on their screens, {@code /chat off [time] [reason]} stops players chatting (until {@code /chat on}, or
 * for the time given: {@code 30s}, {@code 5m}, {@code 1h30m}, a plain number is minutes), {@code /chat slow <seconds>}
 * lets each player send one message per so many seconds, {@code /chat} shows the state. A player who tries while chat
 * is off or too soon is told why and the message goes nowhere (Forge's {@code ServerChatEvent} is refused before any
 * routing; {@code /me} and {@code /teammsg} as well). Whispers ({@code /msg}, {@code /r}) stay open. Staff with
 * {@code camafy.chat.bypass} chat on through both and keep their own chat when everyone's is cleared. Off, on and slow
 * mode are announced through Camafy's announcements; each command gives its sender one message (0.1.144: the
 * announcement, or an answer where the sender doesn't see it or nothing was announced). Nodes {@code camafy.command.chat.clear} and {@code camafy.command.chat.off}
 * (off, on, slow); all three default to operator level 2. Kept in memory: a restart opens chat again. Clearing goes to
 * clients with Camafy over {@code camafy:chatcontrol} (clientbound, optional), which empties the chat as the game does
 * on its own (the sent-message history stays). Server thread.
 */
public final class ChatControl {
    public static final String PATCH = "chat_control";
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("chatcontrol"), "1");
    private static final Pattern DURATION = Pattern.compile("(\\d+)([smhd]?)");
    private static final Set<String> CHAT_COMMANDS = Set.of("me", "teammsg", "tm");

    /** 0: chat is on; {@link Long#MAX_VALUE}: off until turned on; else the clock's millis when it comes back. */
    private static volatile long offUntil;
    private static volatile String offReason = "";
    private static volatile int slowSeconds;
    private static final Map<UUID, Long> LAST_MESSAGE = new ConcurrentHashMap<>();
    private static boolean registered;

    private ChatControl() {}

    /** Called once from Camafy's constructor. */
    public static synchronized void init(IEventBus forge) {
        if (registered) return;
        registered = true;
        NET.clientbound(Clear.class, Clear::encode, Clear::decode, Clear::handle);
        if (!Patches.isOn(PATCH)) return;
        Permissions.entry(Camafy.MODID, "command.chat.clear", 2);
        Permissions.entry(Camafy.MODID, "command.chat.off", 2);
        Permissions.entry(Camafy.MODID, "chat.bypass", 2);
        CamafyCommands.add("chat", "staff: clear players' chat, turn player chat off for a while, slow mode");
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
        forge.addListener(EventPriority.HIGHEST, (ServerChatEvent e) -> {
            Component why = refusal(e.getPlayer(), Util.getMillis(), true);
            if (why != null) {
                e.setCanceled(true);
                e.getPlayer().sendSystemMessage(why);
            }
        });
        forge.addListener(EventPriority.HIGH, (CommandEvent e) -> {
            var nodes = e.getParseResults().getContext().getNodes();
            // 0.1.152: a line said on a channel (/ch <channel> <text>, a [chat] shortcut such as /g) is chat too
            if (nodes.isEmpty() || !CHAT_COMMANDS.contains(nodes.get(0).getNode().getName()) && !ChatChannels.saysSomething(e.getParseResults())) return;
            if (!(e.getParseResults().getContext().getSource().source instanceof ServerPlayer p)) return;
            Component why = refusal(p, Util.getMillis(), true);
            if (why != null) {
                e.setCanceled(true);
                p.sendSystemMessage(why);
            }
        });
        forge.addListener((TickEvent.ServerTickEvent e) -> {
            if (e.phase == TickEvent.Phase.END && e.getServer().getTickCount() % 20 == 0) expire(e.getServer(), Util.getMillis());
        });
        forge.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> LAST_MESSAGE.remove(e.getEntity().getUUID()));
        forge.addListener((ServerStoppedEvent e) -> reset());
    }

    // ---- state ------------------------------------------------------------------------------------------------------

    /** Whether player chat is off at {@code now} (the clock's millis). */
    public static boolean isOff(long now) {
        long until = offUntil;
        return until != 0 && now < until;
    }

    /** The clock's millis chat comes back at, {@link Long#MAX_VALUE} for "until turned on", 0 when it is on. */
    public static long offUntil() {
        return offUntil;
    }

    public static int slowSeconds() {
        return slowSeconds;
    }

    /** Turns player chat off for {@code millis} (0: until {@link #turnOn}), with an announcement. */
    public static void turnOff(@Nullable MinecraftServer server, long millis, String reason, long now) {
        offUntil = millis <= 0 ? Long.MAX_VALUE : now + millis;
        offReason = reason == null ? "" : reason.strip();
        if (server != null) {
            String line = "&cChat is off" + (millis > 0 ? " for " + describe(millis) : "") + "." + (offReason.isEmpty() ? "" : " &7" + offReason);
            announce(server, line);
        }
    }

    /** Turns player chat on again, with an announcement when it was off. */
    public static void turnOn(@Nullable MinecraftServer server) {
        boolean was = offUntil != 0;
        offUntil = 0;
        offReason = "";
        if (was && server != null) announce(server, "&aChat is back on.");
    }

    /** One message per {@code seconds} for each player (0: off). */
    public static void setSlow(@Nullable MinecraftServer server, int seconds) {
        int before = slowSeconds;
        slowSeconds = Math.max(0, seconds);
        LAST_MESSAGE.clear();
        if (server != null && before != slowSeconds) {
            announce(server, slowSeconds > 0 ? "&eSlow mode: one message every " + slowSeconds + " s." : "&aSlow mode is off.");
        }
    }

    /** Forgets everything (a server stopping; tests). */
    public static void reset() {
        offUntil = 0;
        offReason = "";
        slowSeconds = 0;
        LAST_MESSAGE.clear();
    }

    /** A timed off that ran out: chat comes back. */
    public static void expire(@Nullable MinecraftServer server, long now) {
        long until = offUntil;
        if (until != 0 && until != Long.MAX_VALUE && now >= until) turnOn(server);
    }

    /**
     * Why {@code player} may not chat at {@code now}, or null when they may. {@code counts}: a message they may send is
     * taken as sent (for slow mode).
     */
    @Nullable
    public static Component refusal(ServerPlayer player, long now, boolean counts) {
        if (player == null || Permissions.has(player, Camafy.MODID, "chat.bypass", 2)) return null;
        if (isOff(now)) {
            long until = offUntil;
            String back = until == Long.MAX_VALUE ? "" : " It comes back in " + describe(until - now) + ".";
            String reason = offReason.isEmpty() ? "" : " (" + offReason + ")";
            return Component.translatableWithFallback("camafy.chat.control.off_now", "Chat is off right now%s.%s", reason, back)
                    .withStyle(ChatFormatting.RED);
        }
        int slow = slowSeconds;
        if (slow > 0) {
            Long last = LAST_MESSAGE.get(player.getUUID());
            if (last != null && now - last < slow * 1000L) {
                long wait = (slow * 1000L - (now - last) + 999) / 1000;
                return Component.translatableWithFallback("camafy.chat.control.slow_now", "Slow mode: wait %s s before your next message.", wait)
                        .withStyle(ChatFormatting.YELLOW);
            }
            if (counts) LAST_MESSAGE.put(player.getUUID(), now);
        }
        return null;
    }

    /**
     * Empties the chat of {@code targets} on their screens (clients with Camafy); {@code notice} is shown after, as the
     * first line of the empty chat. Returns how many clients were told.
     */
    public static int clear(Collection<ServerPlayer> targets, @Nullable Component notice) {
        int told = 0;
        for (ServerPlayer p : targets) {
            if (p == null || !NET.hasChannel(p)) continue;
            NET.toPlayer(p, new Clear(notice == null ? Component.empty() : notice));
            told++;
        }
        return told;
    }

    /** The players a server-wide clear empties: everyone but the staff who bypass chat control. */
    public static List<ServerPlayer> clearAllTargets(MinecraftServer server) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Permissions.has(p, Camafy.MODID, "chat.bypass", 2)) out.add(p);
        }
        return out;
    }

    /** A duration as staff type it ({@code 30s}, {@code 5m}, {@code 2h}, {@code 1d}, {@code 1h30m}; a bare number is minutes), in millis; -1 when unreadable. */
    public static long parseDuration(String raw) {
        if (raw == null || raw.isBlank()) return -1;
        String s = raw.strip().toLowerCase(Locale.ROOT);
        Matcher m = DURATION.matcher(s);
        long total = 0;
        int at = 0;
        while (m.find()) {
            if (m.start() != at) return -1;
            long n = Long.parseLong(m.group(1).length() > 9 ? "999999999" : m.group(1));
            total += switch (m.group(2)) {
                case "s" -> n * 1000L;
                case "h" -> n * 3_600_000L;
                case "d" -> n * 86_400_000L;
                default -> n * 60_000L; // m, or a bare number
            };
            at = m.end();
        }
        return at == s.length() && at > 0 ? total : -1;
    }

    /** A length of time in words ("4 min 12 s"). */
    public static String describe(long millis) {
        long s = Math.max(1, (millis + 999) / 1000);
        long h = s / 3600, min = (s % 3600) / 60, sec = s % 60;
        StringBuilder b = new StringBuilder();
        if (h > 0) b.append(h).append(" h");
        if (min > 0) b.append(b.length() > 0 ? " " : "").append(min).append(" min");
        if (sec > 0 && h == 0) b.append(b.length() > 0 ? " " : "").append(sec).append(" s");
        return b.toString();
    }

    private static void announce(MinecraftServer server, String line) {
        Announcements.showHere(server, new Announcement(line, "", "", "", 0, "", BossEvent.BossBarColor.YELLOW,
                Announcement.NO_SOUND, 1f, 1f, false));
    }

    // ---- /chat ------------------------------------------------------------------------------------------------------

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        var clearNode = Permissions.require(Camafy.MODID, "command.chat.clear", 2);
        var offNode = Permissions.require(Camafy.MODID, "command.chat.off", 2);
        d.register(Commands.literal("chat").requires(clearNode.or(offNode))
                .executes(ChatControl::status)
                .then(Commands.literal("status").executes(ChatControl::status))
                .then(Commands.literal("clear").requires(clearNode)
                        .executes(ChatControl::clearAll)
                        .then(Commands.argument("players", EntityArgument.players()).executes(ChatControl::clearSome)))
                .then(Commands.literal("off").requires(offNode)
                        .executes(c -> off(c, "", ""))
                        .then(Commands.argument("time", StringArgumentType.word())
                                .executes(c -> off(c, StringArgumentType.getString(c, "time"), ""))
                                .then(Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes(c -> off(c, StringArgumentType.getString(c, "time"), StringArgumentType.getString(c, "reason"))))))
                .then(Commands.literal("on").requires(offNode).executes(c -> {
                    boolean was = offUntil != 0;
                    turnOn(c.getSource().getServer());
                    reply(c.getSource(), was, "turned player chat on",
                            () -> Component.literal(was ? "Chat is on again." : "Chat was on.").withStyle(ChatFormatting.GREEN));
                    return 1;
                }))
                .then(Commands.literal("slow").requires(offNode)
                        .then(Commands.literal("off").executes(c -> slow(c, 0)))
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(0, 3600))
                                .executes(c -> slow(c, IntegerArgumentType.getInteger(c, "seconds"))))));
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        long now = Util.getMillis();
        String off = !isOff(now) ? "on" : offUntil == Long.MAX_VALUE ? "off until /chat on" : "off for " + describe(offUntil - now) + " more";
        String reason = isOff(now) && !offReason.isEmpty() ? " (" + offReason + ")" : "";
        String slow = slowSeconds > 0 ? "one message every " + slowSeconds + " s" : "off";
        c.getSource().sendSuccess(() -> Component.literal("Chat: " + off + reason + ". Slow mode: " + slow + ".").withStyle(ChatFormatting.GRAY), false);
        return isOff(now) ? 0 : 1;
    }

    /**
     * {@code /chat clear}: everyone's chat but staff's. The sender gets one line: the count, as the first line of their
     * emptied chat when theirs was cleared too, else as the command's answer; the other staff are told who cleared it.
     */
    private static int clearAll(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        List<ServerPlayer> targets = clearAllTargets(server);
        ServerPlayer sender = c.getSource().source instanceof ServerPlayer p && targets.contains(p) && NET.hasChannel(p) ? p : null;
        List<ServerPlayer> others = new ArrayList<>(targets);
        if (sender != null) others.remove(sender);
        int told = clear(others, Component.translatableWithFallback("camafy.chat.control.cleared", "The chat was cleared.").withStyle(ChatFormatting.GRAY))
                + (sender != null ? 1 : 0);
        String count = told + " player" + (told == 1 ? "" : "s");
        Component answer = Component.literal("Cleared the chat of " + count + ".").withStyle(ChatFormatting.GRAY);
        if (sender != null) clear(List.of(sender), answer);
        else c.getSource().sendSuccess(() -> answer, false);
        String by = c.getSource().getTextName();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!targets.contains(p) && p != c.getSource().source) {
                p.sendSystemMessage(Component.literal(by + " cleared the chat of " + count + ".").withStyle(ChatFormatting.GRAY));
            }
        }
        audit(c.getSource(), "cleared the chat of " + count);
        return told;
    }

    /** {@code /chat clear <players>}: the sender gets one line, as {@link #clearAll} does. */
    private static int clearSome(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Collection<ServerPlayer> targets = EntityArgument.getPlayers(c, "players");
        ServerPlayer sender = c.getSource().source instanceof ServerPlayer p && targets.contains(p) && NET.hasChannel(p) ? p : null;
        List<ServerPlayer> others = new ArrayList<>(targets);
        if (sender != null) others.remove(sender);
        int told = clear(others, Component.translatableWithFallback("camafy.chat.control.cleared", "The chat was cleared.").withStyle(ChatFormatting.GRAY))
                + (sender != null ? 1 : 0);
        Component answer = Component.literal("Cleared the chat of " + told + " of " + targets.size() + " player" + (targets.size() == 1 ? "" : "s")
                + (told < targets.size() ? " (the others' clients have no Camafy)." : ".")).withStyle(ChatFormatting.GRAY);
        if (sender != null) clear(List.of(sender), answer);
        else c.getSource().sendSuccess(() -> answer, false);
        audit(c.getSource(), "cleared the chat of " + told + " of " + targets.size() + " player(s)");
        return told;
    }

    private static int off(CommandContext<CommandSourceStack> c, String time, String reason) {
        long millis = 0;
        String r = reason;
        if (!time.isEmpty() && !time.equals("-") && !time.equalsIgnoreCase("forever")) {
            millis = parseDuration(time);
            if (millis < 0) {
                // not a time: the whole of it is the reason
                millis = 0;
                r = (time + " " + reason).strip();
            }
        }
        long ms = millis;
        turnOff(c.getSource().getServer(), ms, r, Util.getMillis());
        reply(c.getSource(), true, "turned player chat off" + (ms > 0 ? " for " + describe(ms) : "") + (r.isBlank() ? "" : " (" + r.strip() + ")"),
                () -> Component.literal("Player chat is off" + (ms > 0 ? " for " + describe(ms) : " until /chat on")
                        + ". Staff with camafy.chat.bypass still chat.").withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    private static int slow(CommandContext<CommandSourceStack> c, int seconds) {
        int before = slowSeconds;
        setSlow(c.getSource().getServer(), seconds);
        reply(c.getSource(), before != slowSeconds, seconds > 0 ? "set slow mode to " + seconds + " s" : "turned slow mode off",
                () -> Component.literal(seconds > 0 ? "Slow mode: one message every " + seconds + " s per player." : "Slow mode is off.")
                        .withStyle(ChatFormatting.YELLOW));
        return 1;
    }

    /**
     * Answers a {@code /chat} command with one message (0.1.144). What the command changed is announced to every
     * player of this server and written to its log ({@link #announce}), so a sender who sees that announcement gets
     * nothing more; the answer goes to a sender who didn't see it (RCON, a command block) and whenever nothing was
     * announced ({@code /chat on} while chat is on). The answer is never repeated to the other operators either: they
     * saw the announcement. {@code what}: a player sender's action for the server's log.
     */
    private static void reply(CommandSourceStack source, boolean announced, String what, Supplier<Component> answer) {
        if (announced && seesAnnouncements(source)) {
            audit(source, what);
            return;
        }
        source.sendSuccess(answer, false);
        if (announced) audit(source, what);
    }

    /**
     * Whether the sender of a command sees what {@link #announce} shows on this server: a player online on it, or the
     * server's console (which logs every announcement).
     */
    public static boolean seesAnnouncements(CommandSourceStack source) {
        if (source.source instanceof ServerPlayer p) return source.getServer().getPlayerList().getPlayers().contains(p);
        return source.source == source.getServer();
    }

    /** Who did it, in the server's log (the console's own commands are logged by their announcement or answer). */
    private static void audit(CommandSourceStack source, String what) {
        if (source.source != source.getServer()) Camafy.LOGGER.info("[Camafy] {} {}.", source.getTextName(), what);
    }

    // ---- the message ------------------------------------------------------------------------------------------------

    /** Empty the chat, then show {@code notice} (empty: nothing). */
    public record Clear(Component notice) {
        static void encode(Clear m, FriendlyByteBuf buf) {
            buf.writeComponent(m.notice);
        }

        static Clear decode(FriendlyByteBuf buf) {
            return new Clear(buf.readComponent());
        }

        static void handle(Clear m, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleClient(ctx, () -> () -> net.camacraft.camafy.client.chat.ChatClearClient.clear(m.notice));
        }
    }
}
