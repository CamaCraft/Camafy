package net.camacraft.camafy.bans;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.datafixers.util.Either;
import net.camacraft.camafy.command.CamafyCommands;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.commands.arguments.item.ItemPredicateArgument;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * {@code /itemban} (permission 3; also {@code /camafy itemban}):
 * <pre>
 * add &lt;item|#tag&gt; [&lt;kinds&gt; [&lt;reason&gt;]]   vanilla's item grammar, NBT included: minecraft:potion{Potion:"minecraft:strong_harming"}
 * add hand [nbt] [&lt;kinds&gt; [&lt;reason&gt;]]    the held item; "nbt" bans only stacks with its tag
 * add mod &lt;modid&gt; [&lt;kinds&gt; [&lt;reason&gt;]]  every item of a mod
 * add pattern &lt;glob&gt; [&lt;kinds&gt; [&lt;reason&gt;]]  an IdMatcher pattern: minecraft:*_wool, /regex/
 * remove &lt;spec&gt;      list [&lt;kind&gt;]      kinds      reload      export &lt;name&gt;      import &lt;name|itemblacklist&gt;      sweep
 * menu      take &lt;item&gt; [&lt;count&gt;]      bypass [on|off]     staff who need a banned item (0.1.114; {@link BanMenu}, {@link BanBypass})
 * group [list]      group info &lt;group&gt;      group add &lt;group&gt; &lt;item|hand&gt; [&lt;kinds&gt; [&lt;reason&gt;]]
 * group kinds &lt;group&gt; &lt;kinds&gt;      group move &lt;group&gt; &lt;spec&gt;      group rename &lt;group&gt; &lt;new&gt;
 * group remove &lt;group&gt; [confirm]      group describe &lt;group&gt; name|icon|reason &lt;text|-&gt;   groups (0.1.141; {@link BanGroup})
 * </pre>
 * Kinds are {@code all} or keys joined with plus signs ({@code recipe+jei}; commas work inside quotes). The item node
 * is vanilla's item predicate argument (its completion and errors), the other words are literals or plain strings: no
 * argument type of Camafy's own (clients without it couldn't join) and never two argument nodes under one parent (see
 * {@code /summon}). Messages are translatable with English fallbacks.
 *
 * @since 0.1.70
 */
public final class ItemBanCommand {
    private static final Map<String, String> ENGLISH = Map.ofEntries(
            Map.entry("added", "Banned %s (%s)%s"),
            Map.entry("removed", "Removed %s ban(s) matching %s"),
            Map.entry("none", "No ban matches %s"),
            Map.entry("list.header", "%s item ban(s)%s:"),
            Map.entry("list.empty", "No item bans. /itemban add <item|#tag> [kinds] [reason], add hand, add mod <modid>, add pattern <glob>"),
            Map.entry("list.line", " %s"),
            Map.entry("list.exempt", " (operators exempt: %s, creative exempt: %s)"),
            Map.entry("kinds.header", "Kinds (all = every one of them):"),
            Map.entry("kinds.line", " %s: %s"),
            Map.entry("reloaded", "Reloaded %s ban(s) from %s"),
            Map.entry("fileMissing", "No %s: the list is empty"),
            Map.entry("badFile", "Couldn't read %s: %s (the list in use is unchanged)"),
            Map.entry("exported", "Exported %s ban(s) to %s"),
            Map.entry("imported", "Imported %s ban(s) from %s (%s new)"),
            Map.entry("importMissing", "Nothing to import at %s"),
            Map.entry("swept", "Removed %s banned item(s) from players' inventories and the ground"),
            Map.entry("notice", "%s is banned on this server"),
            Map.entry("noticeReason", "%s is banned on this server: %s"),
            Map.entry("recipes", " (%s recipe(s) removed)"),
            Map.entry("handEmpty", "You hold nothing"),
            Map.entry("badKinds", "Unknown kind \"%s\" (kinds: %s)"),
            Map.entry("badSpec", "%s is not an item id, #tag or pattern"),
            Map.entry("disabled", "Item bans are off (bans.enabled in camafy-common.toml)"),
            Map.entry("reason", " for: %s"),
            Map.entry("deferred", " (clients follow within a second)"),
            Map.entry("menu.title", "Banned items"),
            Map.entry("menu.subtitle", "%s ban(s), %s item(s); bans bypassed for you: %s"),
            Map.entry("menu.on", "on"),
            Map.entry("menu.off", "off"),
            Map.entry("menu.search", "Search by name, id, mod, kind or reason"),
            Map.entry("menu.bypass.on", "Bypass: on"),
            Map.entry("menu.bypass.off", "Bypass: off"),
            Map.entry("menu.bypassTip", "While on, the bans don't apply to you: your items are left alone, and JEI and the creative tabs show the banned items"),
            Map.entry("menu.cardTip", "Click: take one. Right click: take a stack"),
            Map.entry("menu.take", "Take 1"),
            Map.entry("menu.takeN", "Take %s"),
            Map.entry("menu.by", "by %s"),
            Map.entry("menu.empty", "No banned item matches"),
            Map.entry("menu.matches", "%s of %s banned items match (page %s of %s)"),
            Map.entry("menu.prev", "Previous"),
            Map.entry("menu.next", "Next"),
            Map.entry("menu.close", "Close"),
            Map.entry("menu.changed", "The ban list changed: here it is again"),
            Map.entry("menu.gave", "Gave you %s x %s"),
            Map.entry("menu.refused", "You may not take banned items"),
            Map.entry("menu.noScreen", "The menu can't be shown on your client"),
            Map.entry("take.notBanned", "%s is not banned: /give works for it"),
            Map.entry("bypass.on", "Item bans are bypassed for you: your items are left alone, and JEI and the creative tabs show the banned items. /itemban bypass off ends it"),
            Map.entry("bypass.off", "Item bans apply to you again"),
            Map.entry("bypass.still", "Item bans are still bypassed for you (/itemban bypass off ends it)"),
            Map.entry("bypass.suffix", "; the bans are bypassed for you until /itemban bypass off"),
            Map.entry("group.header", "%s group(s) of bans:"),
            Map.entry("group.line", " %s (%s): %s ban(s)%s"),
            Map.entry("group.reason", " - %s"),
            Map.entry("group.unknown", "No group %s (groups: %s)"),
            Map.entry("group.infoHeader", "%s (%s): %s ban(s). Bypass by permission: %s or %s"),
            Map.entry("group.infoMore", " ... and %s more (/itemban list shows every ban)"),
            Map.entry("group.added", "Banned %s (%s) in the group %s%s"),
            Map.entry("group.kinds", "The %s ban(s) of %s now have the kinds %s"),
            Map.entry("group.moved", "Moved %s ban(s) matching %s into the group %s"),
            Map.entry("group.renamed", "The group %s is now %s (%s ban(s))"),
            Map.entry("group.removeAsk", "That lifts all %s ban(s) of %s: /itemban group remove %s confirm"),
            Map.entry("group.removed", "Lifted the %s ban(s) of %s"),
            Map.entry("group.described", "The group %s: %s set"),
            Map.entry("group.badName", "\"%s\" is no group id: use letters, digits and _ (not \"all\")"),
            Map.entry("menu.group", "Group"),
            Map.entry("menu.groupAll", "All (%s)"),
            Map.entry("menu.groupTip", "Click: the next group. Right click: the one before"));

    private static final SuggestionProvider<CommandSourceStack> KINDS = (ctx, b) -> SharedSuggestionProvider.suggest(
            List.of("all", "recipe", "inventory", "pickup", "use", "place", "jei", "creative", "trade", "open", "recipe+jei", "inventory+pickup",
                    "recipe+jei+creative", "trade+jei+creative", "all+open"), b);
    private static final SuggestionProvider<CommandSourceStack> KIND_NAMES = (ctx, b) -> SharedSuggestionProvider.suggest(BanKind.keys(), b);
    private static final SuggestionProvider<CommandSourceStack> ENTRIES = (ctx, b) -> {
        List<String> specs = new ArrayList<>();
        for (BanEntry e : ItemBans.current().entries()) specs.add(e.specText());
        return SharedSuggestionProvider.suggest(specs, b);
    };
    private static final SuggestionProvider<CommandSourceStack> GROUPS = (ctx, b) -> SharedSuggestionProvider.suggest(ItemBans.current().groupIds(), b);
    private static final SuggestionProvider<CommandSourceStack> MOD_IDS = (ctx, b) -> {
        TreeSet<String> namespaces = new TreeSet<>();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) namespaces.add(id.getNamespace());
        return SharedSuggestionProvider.suggest(namespaces, b);
    };
    private static final SuggestionProvider<CommandSourceStack> IMPORTS = (ctx, b) -> {
        List<String> names = new ArrayList<>(BanFile.exportNames());
        names.add("itemblacklist");
        return SharedSuggestionProvider.suggest(names, b);
    };

    /** Adds one ban from a command's pieces. */
    private interface Adder {
        int run(CommandContext<CommandSourceStack> ctx, @Nullable String kinds, @Nullable String reason) throws CommandSyntaxException;
    }

    private ItemBanCommand() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher(), e.getBuildContext()));
    }

    /** A message by its key under {@code camafy.itemban.}, the English text as the fallback. */
    public static MutableComponent message(String key, Object... args) {
        return Component.translatableWithFallback("camafy.itemban." + key, ENGLISH.getOrDefault(key, key), args);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext build) {
        HolderLookup<Item> items = build.holderLookup(Registries.ITEM);
        // whoever may edit the list, or only take banned items (0.1.114: camafy.command.itemban.take opens the menu, take
        // and bypass, so a permissions mod can hand that out apart from editing the list; both are level 3 for operators)
        Predicate<CommandSourceStack> edit = Permissions.require("camafy", "command.itemban", 3);
        Predicate<CommandSourceStack> take = Permissions.require("camafy", BanMenu.PERMISSION, 3);
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("itemban").requires(edit.or(take));
        root.executes(ctx -> list(ctx, null));
        root.then(Commands.literal("add").requires(edit)
                .then(Commands.literal("hand")
                        .executes(ctx -> addHand(ctx, false, null, null))
                        .then(Commands.literal("nbt")
                                .executes(ctx -> addHand(ctx, true, null, null))
                                .then(kindsThenReason((ctx, k, r) -> addHand(ctx, true, k, r))))
                        .then(kindsThenReason((ctx, k, r) -> addHand(ctx, false, k, r))))
                .then(Commands.literal("mod")
                        .then(Commands.argument("modid", StringArgumentType.word()).suggests(MOD_IDS)
                                .executes(ctx -> add(ctx, StringArgumentType.getString(ctx, "modid") + ":*", null, null, null))
                                .then(kindsThenReason((ctx, k, r) -> add(ctx, StringArgumentType.getString(ctx, "modid") + ":*", null, k, r)))))
                .then(Commands.literal("pattern")
                        .then(Commands.argument("pattern", StringArgumentType.greedyString())
                                .executes(ItemBanCommand::addPattern)))
                .then(Commands.argument("item", ItemPredicateArgument.itemPredicate(build))
                        .executes(ctx -> addItem(ctx, items, null, null))
                        .then(kindsThenReason((ctx, k, r) -> addItem(ctx, items, k, r)))));
        root.then(Commands.literal("remove").requires(edit)
                .then(Commands.argument("spec", StringArgumentType.greedyString()).suggests(ENTRIES)
                        .executes(ItemBanCommand::remove)));
        root.then(Commands.literal("list")
                .executes(ctx -> list(ctx, null))
                .then(Commands.argument("kind", StringArgumentType.word()).suggests(KIND_NAMES)
                        .executes(ctx -> list(ctx, StringArgumentType.getString(ctx, "kind")))));
        root.then(Commands.literal("kinds").executes(ItemBanCommand::kinds));
        root.then(Commands.literal("reload").requires(edit).executes(ItemBanCommand::reload));
        root.then(Commands.literal("export").requires(edit)
                .then(Commands.argument("name", StringArgumentType.word()).executes(ItemBanCommand::export)));
        root.then(Commands.literal("import").requires(edit)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(IMPORTS).executes(ItemBanCommand::importList)));
        root.then(Commands.literal("sweep").requires(edit).executes(ItemBanCommand::sweep));
        root.then(Commands.literal("menu").requires(take).executes(ItemBanCommand::menu));
        root.then(Commands.literal("take").requires(take)
                .then(Commands.argument("item", ItemArgument.item(build))
                        .executes(ctx -> take(ctx, 1))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                .executes(ctx -> take(ctx, IntegerArgumentType.getInteger(ctx, "count"))))));
        root.then(Commands.literal("bypass").requires(take)
                .executes(ctx -> bypass(ctx, null))
                .then(Commands.literal("on").executes(ctx -> bypass(ctx, Boolean.TRUE)))
                .then(Commands.literal("off").executes(ctx -> bypass(ctx, Boolean.FALSE))));
        // groups (0.1.141)
        root.then(Commands.literal("group")
                .executes(ItemBanCommand::groupList)
                .then(Commands.literal("list").executes(ItemBanCommand::groupList))
                .then(Commands.literal("info").then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS).executes(ItemBanCommand::groupInfo)))
                .then(Commands.literal("add").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .then(Commands.literal("hand")
                                        .executes(ctx -> addHandTo(ctx, null, null))
                                        .then(kindsThenReason(ItemBanCommand::addHandTo)))
                                .then(Commands.argument("item", ItemPredicateArgument.itemPredicate(build))
                                        .executes(ctx -> addItemTo(ctx, items, null, null))
                                        .then(kindsThenReason((ctx, k, r) -> addItemTo(ctx, items, k, r))))))
                .then(Commands.literal("kinds").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .then(Commands.argument("kinds", StringArgumentType.word()).suggests(KINDS).executes(ItemBanCommand::groupKinds))))
                .then(Commands.literal("move").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .then(Commands.argument("spec", StringArgumentType.greedyString()).suggests(ENTRIES).executes(ItemBanCommand::groupMove))))
                .then(Commands.literal("rename").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .then(Commands.argument("to", StringArgumentType.word()).executes(ItemBanCommand::groupRename))))
                .then(Commands.literal("remove").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .executes(ctx -> groupRemove(ctx, false))
                                .then(Commands.literal("confirm").executes(ctx -> groupRemove(ctx, true)))))
                .then(Commands.literal("describe").requires(edit)
                        .then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
                                .then(Commands.literal("name").then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> groupDescribe(ctx, "name"))))
                                .then(Commands.literal("icon").then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> groupDescribe(ctx, "icon"))))
                                .then(Commands.literal("reason").then(Commands.argument("text", StringArgumentType.greedyString()).executes(ctx -> groupDescribe(ctx, "reason")))))));
        dispatcher.register(root);
    }

    /** {@code <kinds> [<reason>]} under a node: a word with suggestions, then free text. */
    private static RequiredArgumentBuilder<CommandSourceStack, String> kindsThenReason(Adder adder) {
        return Commands.argument("kinds", StringArgumentType.word()).suggests(KINDS)
                .executes(ctx -> adder.run(ctx, StringArgumentType.getString(ctx, "kinds"), null))
                .then(Commands.argument("reason", StringArgumentType.greedyString())
                        .executes(ctx -> adder.run(ctx, StringArgumentType.getString(ctx, "kinds"), StringArgumentType.getString(ctx, "reason"))));
    }

    // ---- add --------------------------------------------------------------------------------------------------------

    private static int addItem(CommandContext<CommandSourceStack> ctx, HolderLookup<Item> items, @Nullable String kinds, @Nullable String reason)
            throws CommandSyntaxException {
        String raw = null;
        for (ParsedCommandNode<CommandSourceStack> node : ctx.getNodes()) {
            if ("item".equals(node.getNode().getName())) raw = node.getRange().get(ctx.getInput());
        }
        final String text = raw == null ? "" : raw;
        Either<ItemParser.ItemResult, ItemParser.TagResult> parsed = ItemParser.parseForTesting(items, new StringReader(text));
        String[] spec = new String[1];
        CompoundTag[] nbt = new CompoundTag[1];
        parsed.ifLeft(r -> {
            spec[0] = r.item().unwrapKey().map(k -> k.location().toString()).orElse(text.replaceFirst("\\{.*$", ""));
            nbt[0] = r.nbt();
        });
        parsed.ifRight(t -> {
            spec[0] = "#" + t.tag().unwrapKey().map(k -> k.location().toString()).orElse(text.replaceFirst("^#", "").replaceFirst("\\{.*$", ""));
            nbt[0] = t.nbt();
        });
        return add(ctx, spec[0], nbt[0], kinds, reason);
    }

    /**
     * {@code add pattern <glob> [<kinds> [<reason>]]} in one greedy string (a pattern holds characters Brigadier's words
     * don't: {@code minecraft:*_wool}, {@code /regex/}): the first word is the pattern, the second the kinds when it reads
     * as kinds, the rest the reason.
     */
    private static int addPattern(CommandContext<CommandSourceStack> ctx) {
        String[] words = StringArgumentType.getString(ctx, "pattern").trim().split("\\s+", 3);
        String spec = words[0];
        String kinds = null, reason = null;
        if (words.length > 1) {
            try {
                BanKind.parse(words[1]);
                kinds = words[1];
                if (words.length > 2) reason = words[2];
            } catch (IllegalArgumentException notKinds) {
                reason = words.length > 2 ? words[1] + " " + words[2] : words[1];
            }
        }
        return add(ctx, spec, null, kinds, reason);
    }

    private static int addHand(CommandContext<CommandSourceStack> ctx, boolean withNbt, @Nullable String kinds, @Nullable String reason)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.isEmpty()) held = player.getItemInHand(InteractionHand.OFF_HAND);
        if (held.isEmpty()) {
            ctx.getSource().sendFailure(message("handEmpty"));
            return 0;
        }
        String spec = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        CompoundTag nbt = withNbt && held.getTag() != null ? held.getTag().copy() : null;
        return add(ctx, spec, nbt, kinds, reason);
    }

    private static int add(CommandContext<CommandSourceStack> ctx, String spec, @Nullable CompoundTag nbt, @Nullable String kindsText, @Nullable String reason) {
        return add(ctx, spec, nbt, kindsText, reason, null);
    }

    private static int add(CommandContext<CommandSourceStack> ctx, String spec, @Nullable CompoundTag nbt, @Nullable String kindsText, @Nullable String reason,
                           @Nullable String group) {
        CommandSourceStack source = ctx.getSource();
        if (!ItemBans.enabled()) {
            source.sendFailure(message("disabled"));
            return 0;
        }
        EnumSet<BanKind> kinds;
        try {
            kinds = BanKind.parse(kindsText);
        } catch (IllegalArgumentException e) {
            source.sendFailure(message("badKinds", e.getMessage(), String.join(", ", BanKind.keys())));
            return 0;
        }
        BanEntry entry;
        try {
            entry = new BanEntry(spec, kinds, nbt, List.of(), reason, source.getTextName(),
                    DateTimeFormatter.ISO_INSTANT.format(Instant.now().truncatedTo(ChronoUnit.SECONDS)), group);
        } catch (IllegalArgumentException e) {
            source.sendFailure(message("badSpec", spec));
            return 0;
        }
        ItemBans.Outcome outcome = ItemBans.ban(source.getServer(), entry);
        MutableComponent suffix = Component.empty();
        if (reason != null && !reason.isBlank()) suffix.append(message("reason", reason));
        if (outcome.recipesRemoved() > 0 && kinds.contains(BanKind.RECIPE)) suffix.append(message("recipes", outcome.recipesRemoved()));
        if (outcome.deferred()) suffix.append(message("deferred"));
        String specText = entry.specText(), kindText = entry.kindsText();
        if (group != null) source.sendSuccess(() -> message("group.added", specText, kindText, group, suffix), true);
        else source.sendSuccess(() -> message("added", specText, kindText, suffix), true);
        return 1;
    }

    // ---- groups (0.1.141) -------------------------------------------------------------------------------------------

    /** The {@code group} argument as a group id, or null after telling the source it is none. */
    private static @Nullable String groupArg(CommandContext<CommandSourceStack> ctx, String name, boolean mustExist) {
        String raw = StringArgumentType.getString(ctx, name);
        String id = BanGroup.sanitize(raw);
        if (id == null || id.equals(BanGroup.ALL)) {
            ctx.getSource().sendFailure(message("group.badName", raw));
            return null;
        }
        if (mustExist && ItemBans.current().group(id) == null) {
            ctx.getSource().sendFailure(message("group.unknown", id, String.join(", ", ItemBans.current().groupIds())));
            return null;
        }
        return id;
    }

    private static int groupList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        BanList list = ItemBans.current();
        List<String> ids = list.groupIds();
        source.sendSuccess(() -> message("group.header", ids.size()), false);
        for (String id : ids) {
            BanGroup g = list.group(id);
            if (g == null) continue;
            MutableComponent reason = g.reason() == null ? Component.empty() : message("group.reason", g.reason());
            source.sendSuccess(() -> message("group.line", g.displayName(), id, list.groupSize(id), reason), false);
        }
        return ids.size();
    }

    private static int groupInfo(CommandContext<CommandSourceStack> ctx) {
        String id = groupArg(ctx, "group", true);
        if (id == null) return 0;
        CommandSourceStack source = ctx.getSource();
        BanList list = ItemBans.current();
        BanGroup g = list.group(id);
        List<BanEntry> in = list.entriesIn(id);
        source.sendSuccess(() -> message("group.infoHeader", g.displayName(), id, in.size(),
                "camafy." + BanGroupBypass.node(id), "camafy." + BanGroupBypass.node(BanGroup.ALL)), false);
        if (g.reason() != null) source.sendSuccess(() -> message("group.reason", g.reason()), false);
        int shown = 0;
        for (BanEntry e : in) {
            if (shown++ >= 30) break;
            source.sendSuccess(() -> message("list.line", e.describe()), false);
        }
        if (in.size() > 30) source.sendSuccess(() -> message("group.infoMore", in.size() - 30), false);
        return in.size();
    }

    private static int addItemTo(CommandContext<CommandSourceStack> ctx, HolderLookup<Item> items, @Nullable String kinds, @Nullable String reason)
            throws CommandSyntaxException {
        String group = groupArg(ctx, "group", false);
        if (group == null) return 0;
        String raw = null;
        for (ParsedCommandNode<CommandSourceStack> node : ctx.getNodes()) {
            if ("item".equals(node.getNode().getName())) raw = node.getRange().get(ctx.getInput());
        }
        final String text = raw == null ? "" : raw;
        Either<ItemParser.ItemResult, ItemParser.TagResult> parsed = ItemParser.parseForTesting(items, new StringReader(text));
        String[] spec = new String[1];
        CompoundTag[] nbt = new CompoundTag[1];
        parsed.ifLeft(r -> {
            spec[0] = r.item().unwrapKey().map(k -> k.location().toString()).orElse(text.replaceFirst("\\{.*$", ""));
            nbt[0] = r.nbt();
        });
        parsed.ifRight(t -> {
            spec[0] = "#" + t.tag().unwrapKey().map(k -> k.location().toString()).orElse(text.replaceFirst("^#", "").replaceFirst("\\{.*$", ""));
            nbt[0] = t.nbt();
        });
        return add(ctx, spec[0], nbt[0], kinds, reason, group);
    }

    private static int addHandTo(CommandContext<CommandSourceStack> ctx, @Nullable String kinds, @Nullable String reason) throws CommandSyntaxException {
        String group = groupArg(ctx, "group", false);
        if (group == null) return 0;
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        ItemStack held = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (held.isEmpty()) held = player.getItemInHand(InteractionHand.OFF_HAND);
        if (held.isEmpty()) {
            ctx.getSource().sendFailure(message("handEmpty"));
            return 0;
        }
        return add(ctx, BuiltInRegistries.ITEM.getKey(held.getItem()).toString(), null, kinds, reason, group);
    }

    private static int groupKinds(CommandContext<CommandSourceStack> ctx) {
        String id = groupArg(ctx, "group", true);
        if (id == null) return 0;
        CommandSourceStack source = ctx.getSource();
        EnumSet<BanKind> kinds;
        try {
            kinds = BanKind.parse(StringArgumentType.getString(ctx, "kinds"));
        } catch (IllegalArgumentException e) {
            source.sendFailure(message("badKinds", e.getMessage(), String.join(", ", BanKind.keys())));
            return 0;
        }
        BanList before = ItemBans.current();
        int n = before.groupSize(id);
        ItemBans.apply(source.getServer(), before.withGroupKinds(id, kinds), true);
        String text = BanKind.describe(kinds);
        source.sendSuccess(() -> message("group.kinds", n, id, text).append(message("deferred")), true);
        return n;
    }

    private static int groupMove(CommandContext<CommandSourceStack> ctx) {
        String id = groupArg(ctx, "group", false);
        if (id == null) return 0;
        CommandSourceStack source = ctx.getSource();
        String spec = StringArgumentType.getString(ctx, "spec").trim();
        BanList before = ItemBans.current();
        int n = 0;
        for (BanEntry e : before.entries()) if (e.item.equals(spec) || e.specText().equals(spec)) n++;
        if (n == 0) {
            source.sendFailure(message("none", spec));
            return 0;
        }
        ItemBans.apply(source.getServer(), before.withEntriesMoved(spec, id), true);
        int moved = n;
        source.sendSuccess(() -> message("group.moved", moved, spec, id).append(message("deferred")), true);
        return n;
    }

    private static int groupRename(CommandContext<CommandSourceStack> ctx) {
        String from = groupArg(ctx, "group", true);
        String to = from == null ? null : groupArg(ctx, "to", false);
        if (from == null || to == null) return 0;
        CommandSourceStack source = ctx.getSource();
        BanList after = ItemBans.current().withGroupRenamed(from, to);
        ItemBans.apply(source.getServer(), after, true);
        int n = after.groupSize(to);
        source.sendSuccess(() -> message("group.renamed", from, to, n).append(message("deferred")), true);
        return n;
    }

    private static int groupRemove(CommandContext<CommandSourceStack> ctx, boolean confirmed) {
        String id = groupArg(ctx, "group", true);
        if (id == null) return 0;
        CommandSourceStack source = ctx.getSource();
        BanList before = ItemBans.current();
        int n = before.groupSize(id);
        if (!confirmed) {
            source.sendSuccess(() -> message("group.removeAsk", n, id, id).withStyle(ChatFormatting.YELLOW), false);
            return 0;
        }
        ItemBans.apply(source.getServer(), before.withoutGroup(id), true);
        source.sendSuccess(() -> message("group.removed", n, id).append(message("deferred")), true);
        return n;
    }

    private static int groupDescribe(CommandContext<CommandSourceStack> ctx, String field) throws CommandSyntaxException {
        String id = groupArg(ctx, "group", false);
        if (id == null) return 0;
        CommandSourceStack source = ctx.getSource();
        String text = StringArgumentType.getString(ctx, "text").trim();
        String value = text.equals("-") ? null : text;
        if (field.equals("icon") && "hand".equalsIgnoreCase(text)) {
            ItemStack held = source.getPlayerOrException().getMainHandItem();
            value = held.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        }
        BanList before = ItemBans.current();
        BanGroup g = before.describedGroups().getOrDefault(id, BanGroup.of(id));
        g = switch (field) {
            case "name" -> g.withName(value);
            case "icon" -> g.withIcon(value);
            default -> g.withReason(value);
        };
        ItemBans.apply(source.getServer(), before.withGroupDescription(g), true);
        String shown = value == null ? "-" : value;
        source.sendSuccess(() -> message("group.described", id, field + " " + shown), true);
        return 1;
    }

    // ---- the rest ---------------------------------------------------------------------------------------------------

    private static int remove(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        String spec = StringArgumentType.getString(ctx, "spec").trim();
        int removed = ItemBans.unban(source.getServer(), spec);
        if (removed == 0) {
            source.sendFailure(message("none", spec));
            return 0;
        }
        source.sendSuccess(() -> message("removed", removed, spec).append(message("deferred")), true);
        return removed;
    }

    private static int list(CommandContext<CommandSourceStack> ctx, @Nullable String kindKey) {
        CommandSourceStack source = ctx.getSource();
        BanList list = ItemBans.current();
        BanKind kind = kindKey == null || kindKey.equalsIgnoreCase("all") ? null : BanKind.byKey(kindKey);
        if (kindKey != null && !kindKey.equalsIgnoreCase("all") && kind == null) {
            source.sendFailure(message("badKinds", kindKey, String.join(", ", BanKind.keys())));
            return 0;
        }
        List<BanEntry> shown = new ArrayList<>();
        for (BanEntry e : list.entries()) if (kind == null || e.has(kind)) shown.add(e);
        if (!ItemBans.enabled()) source.sendSuccess(() -> message("disabled"), false);
        if (shown.isEmpty()) {
            source.sendSuccess(() -> message("list.empty"), false);
            return 0;
        }
        int recipes = BanRecipes.bannedCount(source.getServer().getRecipeManager());
        MutableComponent extra = recipes > 0 ? message("recipes", recipes) : Component.empty();
        source.sendSuccess(() -> message("list.header", shown.size(), extra), false);
        for (BanEntry e : shown) source.sendSuccess(() -> message("list.line", "[" + list.groupOf(e) + "] " + e.describe()), false);
        if (list.exemptOps || list.exemptCreative) source.sendSuccess(() -> message("list.exempt", list.exemptOps, list.exemptCreative), false);
        return shown.size();
    }

    private static int kinds(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        source.sendSuccess(() -> message("kinds.header"), false);
        for (BanKind kind : BanKind.values()) source.sendSuccess(() -> message("kinds.line", kind.key, kind.about), false);
        return BanKind.values().length;
    }

    private static int reload(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        BanFile.Read read = ItemBans.reload(source.getServer());
        String file = BanFile.path().getFileName().toString();
        switch (read.status()) {
            case OK -> source.sendSuccess(() -> message("reloaded", ItemBans.current().size(), file), true);
            case MISSING -> source.sendSuccess(() -> message("fileMissing", file), true);
            case BROKEN -> {
                source.sendFailure(message("badFile", file, read.error()));
                return 0;
            }
        }
        return ItemBans.current().size();
    }

    private static int export(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        Path file = BanFile.exportPath(StringArgumentType.getString(ctx, "name"));
        BanList list = ItemBans.current();
        if (!BanFile.write(file, list)) {
            source.sendFailure(message("badFile", file.getFileName().toString(), "write failed"));
            return 0;
        }
        source.sendSuccess(() -> message("exported", list.size(), file.getFileName().toString()), true);
        return list.size();
    }

    private static int importList(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        MinecraftServer server = source.getServer();
        String name = StringArgumentType.getString(ctx, "name");
        BanList before = ItemBans.current();
        BanList incoming;
        String from;
        if (name.equalsIgnoreCase("itemblacklist")) {
            Path file = server.getWorldPath(LevelResource.ROOT).resolve("serverconfig").resolve("itemblacklist.json");
            from = "serverconfig/itemblacklist.json";
            List<String> ids = BanFile.readItemBlacklist(file);
            if (ids.isEmpty()) {
                source.sendFailure(message("importMissing", from));
                return 0;
            }
            List<BanEntry> entries = new ArrayList<>();
            String when = DateTimeFormatter.ISO_INSTANT.format(Instant.now().truncatedTo(ChronoUnit.SECONDS));
            for (String id : ids) entries.add(new BanEntry(id, BanKind.ALL, null, List.of(), null, "itemblacklist", when));
            incoming = new BanList(entries, false, false);
        } else {
            Path file = BanFile.exportPath(name);
            from = file.getFileName().toString();
            BanFile.Read read = BanFile.read(file);
            if (read.status() == BanFile.Status.MISSING) {
                source.sendFailure(message("importMissing", from));
                return 0;
            }
            if (read.status() == BanFile.Status.BROKEN) {
                source.sendFailure(message("badFile", from, read.error()));
                return 0;
            }
            incoming = read.list();
        }
        BanList merged = before.merged(incoming);
        int added = merged.size() - before.size();
        ItemBans.apply(server, merged, true);
        int count = incoming.size();
        source.sendSuccess(() -> message("imported", count, from, added).append(message("deferred")), true);
        return count;
    }

    private static int sweep(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        int n = ItemBans.sweep(source.getServer());
        source.sendSuccess(() -> message("swept", n), true);
        return n;
    }

    // ---- staff taking banned items (0.1.114) -----------------------------------------------------------------------

    /** {@code menu}: the banned items on the player's screen ({@link BanMenu}). */
    private static int menu(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return BanMenu.open(ctx.getSource().getPlayerOrException()) ? 1 : 0;
    }

    /** {@code take <item> [count]}: a banned stack into the player's inventory, the bans bypassed for them from then on. */
    private static int take(CommandContext<CommandSourceStack> ctx, int count) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ItemInput input = ItemArgument.getItem(ctx, "item");
        int n = Math.max(1, Math.min(count, Math.max(1, input.getItem().getMaxStackSize())));
        ItemStack stack = input.createItemStack(n, false);
        if (ItemBans.current().kindsOf(stack).isEmpty()) {
            source.sendFailure(message("take.notBanned", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
            return 0;
        }
        boolean turnedOn = BanMenu.give(player, stack, "/itemban take");
        Component name = stack.getHoverName();
        source.sendSuccess(() -> message("menu.gave", n, name).append(turnedOn ? message("bypass.suffix") : Component.empty()), false);
        return n;
    }

    /** {@code bypass [on|off]}: the bans off (or on again) for the player alone ({@link BanBypass}); without a word, the other way round. */
    private static int bypass(CommandContext<CommandSourceStack> ctx, @Nullable Boolean on) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayerOrException();
        boolean now = on != null ? on : !BanBypass.applies(player);
        BanBypass.set(player, now);
        source.sendSuccess(() -> message(now ? "bypass.on" : "bypass.off").withStyle(now ? ChatFormatting.YELLOW : ChatFormatting.GREEN), false);
        return now ? 1 : 0;
    }
}
