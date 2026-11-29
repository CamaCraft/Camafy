package net.camacraft.camafy.announce;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.permission.Permissions;
import net.camacraft.camafy.schedule.Schedule;
import net.camacraft.camafy.schedule.ScheduleConfig;
import net.camacraft.camafy.servers.ServerNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.BossEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.time.Instant;
import java.util.List;
import java.util.function.Function;

/**
 * {@code /announce} (0.1.108; {@code camafy.command.announce}, level 2): staff announcements, to the whole network when
 * the server is linked, else this server; {@code /announce here ...} keeps one on this server. Texts take {@code &}
 * colour codes; a title takes {@code |} between the title and its subtitle.
 * <ul>
 * <li>{@code /announce chat <text>}: a chat line with the sound.</li>
 * <li>{@code /announce title <title> [| <subtitle>]}: a title on everyone's screen, and nothing in chat (0.1.134:
 * until then it was also sent as a chat line).</li>
 * <li>{@code /announce actionbar <text>}: a line over the hotbar.</li>
 * <li>{@code /announce countdown <seconds> <text>}: a boss bar emptying for that long ({@code {time}} in the text is
 * what is left), and nothing in chat (0.1.134).</li>
 * An announcement shows in chat only when it has a chat line: {@code /announce chat}, or an entry of the file with
 * {@code "chat"} beside its title or countdown.
 * <li>{@code /announce send <id>}: an announcement of {@code config/camafy-announcements.json}, now.</li>
 * <li>{@code /announce list}, {@code /announce reload}: the file's announcements and when each comes next; read it again.</li>
 * </ul>
 */
final class AnnounceCommand {

    private AnnounceCommand() {}

    static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("announce").requires(Permissions.require(Camafy.MODID, "command.announce", 2));
        styles(root, true);
        LiteralArgumentBuilder<CommandSourceStack> here = Commands.literal("here");
        styles(here, false);
        root.then(here);
        root.then(Commands.literal("send").then(Commands.argument("id", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Announcements.scheduled().keySet(), b))
                .executes(c -> {
                    String id = StringArgumentType.getString(c, "id");
                    Announcement a = Announcements.byId(id);
                    if (a == null) return fail(c.getSource(), "No announcement '" + id + "' in " + Announcements.FILE + ".");
                    return sent(c, a);
                })));
        root.then(Commands.literal("list").executes(c -> list(c.getSource())));
        // 0.1.111: the rules that follow what players do
        root.then(Commands.literal("rules").executes(c -> rules(c.getSource())));
        root.then(Commands.literal("test").then(Commands.argument("id", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(AnnounceRules.rules().stream().map(AnnounceRule::id), b))
                .executes(c -> test(c, c.getSource().getPlayerOrException()))
                .then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                        .executes(c -> test(c, net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "player"))))));
        root.then(Commands.literal("reset").then(Commands.argument("player", net.minecraft.commands.arguments.EntityArgument.player())
                .executes(c -> reset(c, null))
                .then(Commands.argument("id", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(AnnounceRules.rules().stream().filter(AnnounceRule::once).map(AnnounceRule::id), b))
                        .executes(c -> reset(c, StringArgumentType.getString(c, "id"))))));
        root.then(Commands.literal("reload").executes(c -> {
            List<String> problems = Announcements.reload();
            int n = Announcements.scheduled().size() + AnnounceRules.rules().size();
            if (problems.isEmpty()) c.getSource().sendSuccess(() -> Component.literal("Read " + n + " announcement(s) from " + Announcements.FILE + "."), true);
            else {
                c.getSource().sendFailure(Component.literal("Read " + n + " announcement(s) from " + Announcements.FILE + ", with " + problems.size() + " problem(s):"));
                for (String p : problems) c.getSource().sendFailure(Component.literal(" - " + p));
            }
            return n;
        }));
        d.register(root);
    }

    /** chat, title, actionbar, countdown under {@code node}; {@code network}: to the network when linked. */
    private static void styles(LiteralArgumentBuilder<CommandSourceStack> node, boolean network) {
        node.then(Commands.literal("chat").then(text(c -> make(StringArgumentType.getString(c, "text"), "", "", "", 0, network))));
        node.then(Commands.literal("title").then(text(c -> {
            String raw = StringArgumentType.getString(c, "text");
            int bar = raw.indexOf('|');
            String title = bar < 0 ? raw.trim() : raw.substring(0, bar).trim(), sub = bar < 0 ? "" : raw.substring(bar + 1).trim();
            // 0.1.134: a title only (it was sent as a chat line too, so every title showed twice)
            return make("", title, sub, "", 0, network);
        })));
        node.then(Commands.literal("actionbar").then(text(c -> make("", "", "", StringArgumentType.getString(c, "text"), 0, network))));
        node.then(Commands.literal("countdown").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86_400))
                .then(text(c -> {
                    String t = StringArgumentType.getString(c, "text");
                    int s = IntegerArgumentType.getInteger(c, "seconds");
                    // 0.1.134: the boss bar only, no chat line beside it
                    return new Announcement("", "", "", "", s,
                            t.contains("{time}") ? t : t + " &7{time}", BossEvent.BossBarColor.YELLOW, null, 1f, 1f, network);
                }))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> text(Function<CommandContext<CommandSourceStack>, Announcement> made) {
        return Commands.argument("text", StringArgumentType.greedyString()).executes(c -> sent(c, made.apply(c)));
    }

    private static Announcement make(String chat, String title, String sub, String actionbar, int countdown, boolean network) {
        return new Announcement(chat, title, sub, actionbar, countdown, "", BossEvent.BossBarColor.YELLOW, null, 1f, 1f, network);
    }

    private static int sent(CommandContext<CommandSourceStack> c, Announcement a) {
        if (!AnnounceConfig.enabled()) return fail(c.getSource(), "Announcements are switched off ([announce] enabled in camafy-common.toml).");
        Announcements.send(c.getSource().getServer(), a);
        boolean far = a.network() && ServerNetwork.connected();
        c.getSource().sendSuccess(() -> Component.literal("Announced " + (far ? "on every server of the network." : "on this server.")).withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int list(CommandSourceStack source) {
        var all = Announcements.scheduled();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No announcements in " + Announcements.FILE + " (in the config folder)."), false);
            return 0;
        }
        Instant now = Instant.now();
        for (Announcements.Scheduled s : all.values()) {
            String next = s.schedule().always() ? "only by /announce send" : s.schedule().next(now, ScheduleConfig.zone())
                    .map(w -> "next " + Schedule.at(w.start(), ScheduleConfig.zone()) + " (in " + Schedule.span(java.time.Duration.between(now, w.start())) + ")")
                    .orElse("no time to come");
            source.sendSuccess(() -> Component.literal(s.id() + ": " + s.schedule().describe() + "; " + next + (s.announcement().network() ? "" : ", this server only")), false);
        }
        if (!Announcements.problems().isEmpty()) source.sendFailure(Component.literal(Announcements.problems().size() + " problem(s) in the file: /announce reload names them."));
        return all.size();
    }

    private static int rules(CommandSourceStack source) {
        var all = AnnounceRules.rules();
        if (all.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No rules in " + Announcements.FILE + " (entries with \"when\"; "
                    + "camafy-announcements.example.json in the config folder shows them)."), false);
        }
        for (AnnounceRule r : all) source.sendSuccess(() -> Component.literal(r.id() + ": " + r.describe()), false);
        AnnounceRules.ServerList list = AnnounceRules.serverList();
        if (list != null) {
            source.sendSuccess(() -> Component.literal("server list: " + list.motds().size() + " text(s)"
                    + (list.motds().size() > 1 ? ", " + list.pick().id + (list.pick() == AnnounceRule.Pick.DAY ? "" : " every " + list.everySeconds() + " s") : "")), false);
        }
        if (!Announcements.problems().isEmpty()) source.sendFailure(Component.literal(Announcements.problems().size() + " problem(s) in the file: /announce reload names them."));
        return all.size();
    }

    /** Shows a rule now as if its event had happened to {@code player}; its commands only for staff who may run them. */
    private static int test(CommandContext<CommandSourceStack> c, net.minecraft.server.level.ServerPlayer player) {
        String id = StringArgumentType.getString(c, "id");
        AnnounceRule rule = AnnounceRules.byId(id);
        if (rule == null) return fail(c.getSource(), "No rule '" + id + "' in " + Announcements.FILE + " (/announce rules lists them).");
        if (!AnnounceConfig.enabled()) return fail(c.getSource(), "Announcements are switched off ([announce] enabled in camafy-common.toml).");
        boolean commands = Permissions.has(c.getSource(), Camafy.MODID, "command.announce.commands", 4);
        AnnounceRules.test(rule, player, commands);
        String note = rule.commands().isEmpty() ? "" : commands ? ", its commands run" : ", its commands not run (camafy.command.announce.commands)";
        c.getSource().sendSuccess(() -> Component.literal("Showed " + id + " for " + player.getGameProfile().getName() + " (to " + rule.to().id + note + ").")
                .withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> c, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        net.minecraft.server.level.ServerPlayer player = net.minecraft.commands.arguments.EntityArgument.getPlayer(c, "player");
        AnnounceRules.resetOnce(player, id);
        c.getSource().sendSuccess(() -> Component.literal((id == null ? "Every once-only rule" : id) + " will show to "
                + player.getGameProfile().getName() + " again.").withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
