package net.camacraft.camafy.news;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.permission.Permissions;
import net.camacraft.camafy.screen.ServerScreens;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * {@code /news} and {@code /patchnotes} (0.1.147), there only while {@code [news] url} is set (a hub's button can ask
 * whether the server has {@code /news}). Reading: {@code camafy.command.news} (everyone). Staff:
 * {@code camafy.command.news.admin} (level 2): {@code /news refresh}, {@code /news status}, {@code /news reset <players>}
 * (they see the newest update again at their next login), {@code /news whatsnew <players>} (the login check now).
 */
final class NewsCommand {
    private NewsCommand() {}

    static void init(IEventBus forge) {
        CamafyCommands.add("news", "news and patch notes from the website ([news] url): the News screen, a tab, a post; refresh, status, reset, whatsnew");
        Permissions.entry("camafy", "command.news", 0);
        Permissions.entry("camafy", "command.news.admin", 2);
        forge.addListener((RegisterCommandsEvent e) -> {
            if (NewsConfig.active()) register(e.getDispatcher());
        });
    }

    /** The address was set while the server runs: the commands are added and sent to the players. Server thread. */
    static void registerLive(MinecraftServer server) {
        CommandDispatcher<CommandSourceStack> d = server.getCommands().getDispatcher();
        if (d.getRoot().getChild("news") != null) return;
        register(d);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) server.getCommands().sendCommands(p);
    }

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        Predicate<CommandSourceStack> read = Permissions.require("camafy", "command.news", 0);
        Predicate<CommandSourceStack> admin = Permissions.require("camafy", "command.news.admin", 2);
        d.register(Commands.literal("news").requires(s -> read.test(s) || admin.test(s))
                .executes(c -> open(c, null))
                .then(Commands.literal("read").requires(read)
                        .then(Commands.argument("post", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(News.posts().stream().map(NewsPost::key), b))
                                .executes(NewsCommand::read)))
                .then(Commands.literal("refresh").requires(admin).executes(NewsCommand::refresh))
                .then(Commands.literal("status").requires(admin).executes(NewsCommand::status))
                .then(Commands.literal("reset").requires(admin)
                        .then(Commands.argument("players", EntityArgument.players()).executes(NewsCommand::reset)))
                .then(Commands.literal("whatsnew").requires(admin)
                        .then(Commands.argument("players", EntityArgument.players()).executes(NewsCommand::whatsNew)))
                .then(Commands.argument("tab", StringArgumentType.word()).requires(read)
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(News.tabs().stream().map(NewsTab::id), b))
                        .executes(c -> open(c, StringArgumentType.getString(c, "tab")))));
        d.register(Commands.literal("patchnotes").requires(read).executes(c -> open(c, NewsScreens.patchNotesTab() == null ? "patch-notes" : NewsScreens.patchNotesTab())));
    }

    private static int open(CommandContext<CommandSourceStack> c, String tab) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        if (!NewsConfig.active()) {
            c.getSource().sendFailure(Component.literal("There is no news on this server."));
            return 0;
        }
        if (tab != null && News.tabs().stream().noneMatch(t -> t.id().equals(tab))) {
            c.getSource().sendFailure(Component.literal("No such page of the news: " + tab));
            return 0;
        }
        ServerScreens.Shown shown = News.open(p, tab);
        if (shown != ServerScreens.Shown.SCREEN) {
            lines(c.getSource(), tab);
            return shown == ServerScreens.Shown.NONE ? 0 : 1;
        }
        return 1;
    }

    /** A client that can't draw screens: the newest posts as chat lines. */
    private static void lines(CommandSourceStack source, String tab) {
        List<NewsPost> posts = tab == null ? News.posts() : News.posts(tab);
        if (posts.isEmpty()) {
            source.sendSuccess(() -> Component.literal(News.loaded() ? "Nothing has been posted yet." : "The news has not been fetched yet."), false);
            return;
        }
        for (NewsPost p : posts.subList(0, Math.min(5, posts.size()))) {
            source.sendSuccess(() -> Component.literal(p.title()).withStyle(ChatFormatting.GOLD)
                    .append(Component.literal("  " + NewsScreens.dateAndTags(p, null)).withStyle(ChatFormatting.GRAY)), false);
        }
    }

    private static int read(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        NewsPost post = News.post(StringArgumentType.getString(c, "post"));
        if (post == null) {
            c.getSource().sendFailure(Component.literal("That post is not in the news any more."));
            return 0;
        }
        if (News.openPost(p, post) != ServerScreens.Shown.SCREEN) {
            c.getSource().sendSuccess(() -> Component.literal(post.title()).withStyle(ChatFormatting.GOLD)
                    .append(Component.literal(post.summary().isEmpty() ? "" : "\n" + post.summary()).withStyle(ChatFormatting.WHITE)), false);
        }
        return 1;
    }

    private static int refresh(CommandContext<CommandSourceStack> c) {
        CommandSourceStack source = c.getSource();
        source.sendSuccess(() -> Component.literal("Fetching the news from " + NewsConfig.url() + " ..."), false);
        News.refresh(source.getServer()).thenAccept(line -> source.getServer().execute(() ->
                source.sendSuccess(() -> Component.literal("News: " + line), true)));
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> c) {
        NewsFeed.Snapshot s = NewsFeed.current();
        List<String> lines = new ArrayList<>();
        lines.add("News: " + (NewsConfig.active() ? NewsConfig.url() : "off (no [news] url)"));
        if (s != null) {
            lines.add(" " + s.posts().size() + " posts (" + s.format() + "), fetched " + NewsScreens.ago(s.fetched()) + (s.fromDisk() ? ", from the copy on disk" : ""));
            List<String> tabs = new ArrayList<>();
            for (NewsTab t : s.tabs()) tabs.add(t.id() + " " + News.posts(t.id()).size());
            lines.add(" tabs: " + String.join(", ", tabs));
        } else {
            lines.add(" nothing held yet");
        }
        lines.add(" last fetch " + NewsScreens.ago(NewsFeed.lastAttempt()) + ": " + NewsFeed.lastResult() + (NewsFeed.running() ? " (one is on its way)" : ""));
        if (NewsFeed.nextFetch() > 0) lines.add(" next in " + Math.max(0, (NewsFeed.nextFetch() - System.currentTimeMillis()) / 1000) + " s, every " + NewsConfig.refreshMinutes() + " minutes");
        lines.add(" what's new: " + (NewsConfig.whatsNew() ? "on, tags " + NewsConfig.whatsNewTags() : "off") + "; " + WhatsNew.counts() + "; " + WhatsNew.pending() + " waiting");
        lines.add(" the copy on disk: " + NewsFeed.dir());
        String text = String.join("\n", lines);
        c.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int reset(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        for (ServerPlayer p : players) WhatsNew.reset(p);
        c.getSource().sendSuccess(() -> Component.literal(players.size() + " player(s) will see the newest update again at their next login."), true);
        return players.size();
    }

    private static int whatsNew(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        for (ServerPlayer p : players) WhatsNew.check(p);
        c.getSource().sendSuccess(() -> Component.literal("Checking what's new for " + players.size() + " player(s)."), true);
        return players.size();
    }
}
