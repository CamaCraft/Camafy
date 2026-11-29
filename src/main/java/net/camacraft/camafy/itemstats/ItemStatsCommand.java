package net.camacraft.camafy.itemstats;

import com.google.common.collect.Multimap;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.itemstats.ItemStatRules.Change;
import net.camacraft.camafy.itemstats.ItemStatRules.Resolved;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceOrTagArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * {@code /itemstats} (also {@code /camafy itemstats}; 0.1.134, patch {@code item_stats}; permission
 * {@code camafy.command.itemstats}, operator level 2): an item's values changed while the server runs.
 * <ul>
 * <li>{@code set <target> <stat> <value>}: the stat is that value from now on.</li>
 * <li>{@code multiply <target> <stat> <factor>}: the item's own value times the factor.</li>
 * <li>{@code reset <target> [<stat>]}: the item's own value again (without a stat: the whole rule).</li>
 * <li>{@code info [<item>|hand]}: each stat's own value, the rule that changes it and the result.</li>
 * <li>{@code list}, {@code reload} (the file read again), {@code network on|off} (the rules shared with the network).</li>
 * </ul>
 * A target is an item id ({@code minecraft:diamond_sword}), a tag ({@code #minecraft:pickaxes}), {@code hand} (the item
 * held) or {@code pattern "<pattern>"} (ids with {@code *} and {@code ?}, in quotes). The stats are {@link ItemStat}'s.
 */
public final class ItemStatsCommand {
    public static final String NODE = "command.itemstats";
    public static final int LEVEL = 2;
    private static final SimpleCommandExceptionType NO_ITEM_HELD = new SimpleCommandExceptionType(Component.literal("Hold the item in your main hand"));
    private static final SuggestionProvider<CommandSourceStack> STATS = (ctx, b) -> {
        List<String> ids = new ArrayList<>();
        for (ItemStat s : ItemStat.VALUES) ids.add(s.id);
        return SharedSuggestionProvider.suggest(ids, b);
    };
    private static final SuggestionProvider<CommandSourceStack> RULE_TARGETS = (ctx, b) -> {
        List<String> targets = new ArrayList<>();
        for (ItemStatRules.Rule r : ItemStats.rules().rules()) targets.add(r.target.indexOf('*') >= 0 || r.target.indexOf('?') >= 0 || r.target.startsWith("/") ? "\"" + r.target + "\"" : r.target);
        return SharedSuggestionProvider.suggest(targets, b);
    };

    private ItemStatsCommand() {}

    static void init(IEventBus forge) {
        Permissions.entry(Camafy.MODID, NODE, LEVEL);
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher(), e.getBuildContext()));
    }

    /** A target of the command, read from its context. */
    private interface Target {
        String read(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    private static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext build) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("itemstats").requires(Permissions.require(Camafy.MODID, NODE, LEVEL));
        root.executes(ctx -> list(ctx.getSource()));
        root.then(targets(Commands.literal("set"), build, target -> Commands.argument("stat", StringArgumentType.word()).suggests(STATS)
                .then(Commands.argument("value", StringArgumentType.word())
                        .executes(ctx -> change(ctx, target.read(ctx), StringArgumentType.getString(ctx, "value"))))));
        root.then(targets(Commands.literal("multiply"), build, target -> Commands.argument("stat", StringArgumentType.word()).suggests(STATS)
                .then(Commands.argument("factor", DoubleArgumentType.doubleArg(0.01, 100))
                        .executes(ctx -> change(ctx, target.read(ctx), "x" + DoubleArgumentType.getDouble(ctx, "factor"))))));
        // reset: the whole rule of a target, or one stat of it; a rule is also named as the list shows it
        LiteralArgumentBuilder<CommandSourceStack> reset = Commands.literal("reset");
        reset.then(Commands.literal("all").executes(ctx -> resetAll(ctx.getSource())));
        reset.then(Commands.literal("hand")
                .executes(ctx -> reset(ctx.getSource(), held(ctx), null))
                .then(Commands.argument("stat", StringArgumentType.word()).suggests(STATS)
                        .executes(ctx -> reset(ctx.getSource(), held(ctx), StringArgumentType.getString(ctx, "stat")))));
        reset.then(Commands.argument("target", StringArgumentType.string()).suggests(RULE_TARGETS)
                .executes(ctx -> reset(ctx.getSource(), StringArgumentType.getString(ctx, "target"), null))
                .then(Commands.argument("stat", StringArgumentType.word()).suggests(STATS)
                        .executes(ctx -> reset(ctx.getSource(), StringArgumentType.getString(ctx, "target"), StringArgumentType.getString(ctx, "stat")))));
        reset.then(Commands.argument("item", ResourceOrTagArgument.resourceOrTag(build, Registries.ITEM))
                .executes(ctx -> reset(ctx.getSource(), itemOrTag(ctx), null))
                .then(Commands.argument("stat", StringArgumentType.word()).suggests(STATS)
                        .executes(ctx -> reset(ctx.getSource(), itemOrTag(ctx), StringArgumentType.getString(ctx, "stat")))));
        root.then(reset);
        root.then(Commands.literal("info")
                .executes(ctx -> info(ctx.getSource(), heldStack(ctx)))
                .then(Commands.literal("hand").executes(ctx -> info(ctx.getSource(), heldStack(ctx))))
                .then(Commands.argument("item", net.minecraft.commands.arguments.item.ItemArgument.item(build))
                        .executes(ctx -> info(ctx.getSource(), new ItemStack(net.minecraft.commands.arguments.item.ItemArgument.getItem(ctx, "item").getItem())))));
        root.then(Commands.literal("list").executes(ctx -> list(ctx.getSource())));
        root.then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())));
        root.then(Commands.literal("network")
                .executes(ctx -> network(ctx.getSource(), null))
                .then(Commands.literal("on").executes(ctx -> network(ctx.getSource(), Boolean.TRUE)))
                .then(Commands.literal("off").executes(ctx -> network(ctx.getSource(), Boolean.FALSE))));
        d.register(root);
    }

    /** {@code hand}, {@code pattern "<pattern>"} and {@code <item|#tag>} under {@code node}, each followed by what {@code rest} builds. */
    private static LiteralArgumentBuilder<CommandSourceStack> targets(LiteralArgumentBuilder<CommandSourceStack> node, CommandBuildContext build,
                                                                      Function<Target, ArgumentBuilder<CommandSourceStack, ?>> rest) {
        node.then(Commands.literal("hand").then(rest.apply(ItemStatsCommand::held)));
        node.then(Commands.literal("pattern").then(Commands.argument("pattern", StringArgumentType.string())
                .then(rest.apply(ctx -> StringArgumentType.getString(ctx, "pattern")))));
        node.then(Commands.argument("item", ResourceOrTagArgument.resourceOrTag(build, Registries.ITEM))
                .then(rest.apply(ItemStatsCommand::itemOrTag)));
        return node;
    }

    private static String itemOrTag(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return ResourceOrTagArgument.getResourceOrTag(ctx, "item", Registries.ITEM).unwrap()
                .map(item -> item.key().location().toString(), tag -> "#" + tag.key().location());
    }

    private static ItemStack heldStack(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ItemStack stack = ctx.getSource().getPlayerOrException().getMainHandItem();
        if (stack.isEmpty()) throw NO_ITEM_HELD.create();
        return stack;
    }

    private static String held(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        return String.valueOf(BuiltInRegistries.ITEM.getKey(heldStack(ctx).getItem()));
    }

    // ------------------------------------------------------------------ set, multiply, reset

    private static int change(CommandContext<CommandSourceStack> ctx, String rawTarget, String rawValue) {
        CommandSourceStack source = ctx.getSource();
        ItemStat stat = ItemStat.byId(StringArgumentType.getString(ctx, "stat"));
        if (stat == null) return fail(source, "No stat " + StringArgumentType.getString(ctx, "stat") + " (" + statNames() + ")");
        String target = ItemStatRules.normalTarget(rawTarget);
        List<String> problems = new ArrayList<>();
        Change change = ItemStatRules.parseChange(stat, rawValue, problems, target);
        if (change == null) return fail(source, problems.isEmpty() ? "That value doesn't read" : problems.get(0));
        ItemStatRules next = ItemStats.rules().with(target, stat, change);
        ItemStatRules.Rule rule = next.rule(target);
        if (rule == null || !rule.valid()) return fail(source, target + " is no item id, #tag or pattern");
        Item item = exactItem(target);
        if (rule.kind == ItemStatRules.Kind.EXACT && item == null) return fail(source, "No item " + target);
        String before = item == null ? null : shown(stat, new ItemStack(item));
        ItemStats.apply(source.getServer(), next, true, true);
        String after = item == null ? null : shown(stat, new ItemStack(item));
        StringBuilder text = new StringBuilder(target).append(' ').append(stat.id).append(": ").append(change.multiply() ? "the item's own times " + ItemStatRules.number(change.value()) : ItemStatRules.number(change.value()));
        if (item != null) {
            if (after == null) text.append(" (this item has no ").append(stat.id.replace('_', ' ')).append(" to change: nothing changes for it)");
            else text.append(" (").append(before == null ? "-" : before).append(" -> ").append(after).append(')');
            Change winner = ItemStats.resolved(item).get(stat);
            if (winner != change) text.append("; another rule decides this item");
        }
        if (next.network) text.append("; shared with the network");
        String line = text.toString();
        source.sendSuccess(() -> Component.literal(line), true);
        return 1;
    }

    private static int reset(CommandSourceStack source, String rawTarget, @Nullable String rawStat) {
        String target = ItemStatRules.normalTarget(rawTarget);
        ItemStat stat = null;
        if (rawStat != null) {
            stat = ItemStat.byId(rawStat);
            if (stat == null) return fail(source, "No stat " + rawStat + " (" + statNames() + ")");
        }
        ItemStatRules rules = ItemStats.rules();
        ItemStatRules.Rule rule = rules.rule(target);
        if (rule == null || (stat != null && !rule.changes().containsKey(stat))) {
            return fail(source, "No rule for " + target + (stat == null ? "" : " " + stat.id) + " (/itemstats list shows them)");
        }
        ItemStats.apply(source.getServer(), rules.without(target, stat), true, true);
        String what = target + (stat == null ? "" : " " + stat.id);
        source.sendSuccess(() -> Component.literal(what + ": the item's own again"), true);
        return 1;
    }

    private static int resetAll(CommandSourceStack source) {
        ItemStatRules rules = ItemStats.rules();
        int n = rules.rules().size();
        if (n == 0) return fail(source, "There are no rules");
        ItemStats.apply(source.getServer(), ItemStatRules.EMPTY.withNetwork(rules.network), true, true);
        source.sendSuccess(() -> Component.literal(n + " rule(s) removed: every item has its own values again"), true);
        return n;
    }

    // ------------------------------------------------------------------ info, list, reload, network

    private static int info(CommandSourceStack source, ItemStack stack) {
        Item item = stack.getItem();
        Resolved resolved = ItemStats.resolved(item);
        StringBuilder text = new StringBuilder(String.valueOf(BuiltInRegistries.ITEM.getKey(item))).append(resolved.any() ? "" : " (no rule)");
        int lines = 0;
        for (ItemStat stat : ItemStat.VALUES) {
            String own = own(stat, stack);
            String now = shown(stat, stack);
            Change change = resolved.get(stat);
            if (own == null && now == null && change == null) continue;
            text.append("\n ").append(stat.id).append(": ");
            if (change == null) text.append(now == null ? "-" : now);
            else {
                text.append(own == null ? "-" : own).append(" -> ").append(now == null ? "- (nothing to change)" : now)
                        .append("  [").append(resolved.from(stat)).append(": ").append(change.text()).append(']');
            }
            lines++;
        }
        if (lines == 0) text.append("\n no stats to change (not a tool, a weapon or armour)");
        String out = text.toString();
        source.sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    private static int list(CommandSourceStack source) {
        ItemStatRules rules = ItemStats.rules();
        if (rules.isEmpty()) {
            source.sendSuccess(() -> Component.literal("No item stat rules (/itemstats set <item|#tag|hand> <stat> <value>; stats: " + statNames() + ")"), false);
            return 0;
        }
        StringBuilder text = new StringBuilder(rules.rules().size() + " item stat rule(s)" + (rules.network ? ", shared with the network" : ", this server's own") + ":");
        for (ItemStatRules.Rule r : rules.rules()) text.append("\n ").append(r.describe());
        if (!ItemStats.problems().isEmpty()) text.append("\n").append(ItemStats.problems().size()).append(" problem(s) in ").append(ItemStats.FILE).append(": /itemstats reload names them");
        String out = text.toString();
        source.sendSuccess(() -> Component.literal(out), false);
        return rules.rules().size();
    }

    private static int reload(CommandSourceStack source) {
        boolean ok = ItemStats.loadFile(source.getServer());
        ItemStatsSync.sendAll(source.getServer());
        List<String> problems = ItemStats.problems();
        if (!ok) return fail(source, problems.isEmpty() ? ItemStats.FILE + " can't be read" : problems.get(0));
        source.sendSuccess(() -> Component.literal("Read " + ItemStats.rules() + " from " + ItemStats.FILE
                + (problems.isEmpty() ? "" : ", with " + problems.size() + " problem(s):")), true);
        for (String p : problems) source.sendFailure(Component.literal(" - " + p));
        return ItemStats.rules().rules().size();
    }

    private static int network(CommandSourceStack source, @Nullable Boolean on) {
        if (on == null) {
            boolean now = ItemStats.rules().network;
            source.sendSuccess(() -> Component.literal(now ? "The rules are shared with the network (the shared storage, " + ItemStats.NAMESPACE + ")"
                    : "The rules are this server's own (" + ItemStats.FILE + "); /itemstats network on shares them with the network"), false);
            return now ? 1 : 0;
        }
        ItemStats.setNetwork(source.getServer(), on);
        source.sendSuccess(() -> Component.literal(on ? "The rules are shared with the network from now on: the stored ones are taken if there are any, else this server's are stored"
                : "The rules are this server's own from now on").withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    // ------------------------------------------------------------------ values

    @Nullable
    private static Item exactItem(String target) {
        if (target.startsWith("#") || ItemStatRules.isPattern(target)) return null;
        ResourceLocation id = ResourceLocation.tryParse(target);
        return id == null || !BuiltInRegistries.ITEM.containsKey(id) ? null : BuiltInRegistries.ITEM.get(id);
    }

    /** The stat as the game has it now for the stack (the rules in force), or null when the item has none. */
    @Nullable
    public static String shown(ItemStat stat, ItemStack stack) {
        Double v = value(stat, stack, true);
        return v == null ? null : ItemStatRules.number(v);
    }

    /** The stat as the item alone has it (no rule), or null when it has none. */
    @Nullable
    public static String own(ItemStat stat, ItemStack stack) {
        Double v = value(stat, stack, false);
        return v == null ? null : ItemStatRules.number(v);
    }

    @Nullable
    private static Double value(ItemStat stat, ItemStack stack, boolean tuned) {
        Item item = stack.getItem();
        Change change = tuned ? ItemStats.resolved(item).get(stat) : null;
        Attribute attribute = stat.attribute();
        if (attribute != null) {
            EquipmentSlot slot = stat.mainHand ? EquipmentSlot.MAINHAND : LivingEntity.getEquipmentSlotForItem(stack);
            Multimap<Attribute, AttributeModifier> modifiers = tuned ? stack.getAttributeModifiers(slot) : item.getAttributeModifiers(slot, stack);
            double sum = 0;
            boolean any = false;
            for (AttributeModifier m : modifiers.get(attribute)) {
                if (m.getOperation() != AttributeModifier.Operation.ADDITION) continue;
                sum += m.getAmount();
                any = true;
            }
            return any ? sum + stat.shownBase : null;
        }
        switch (stat) {
            case DURABILITY -> {
                int own = item.getMaxDamage(stack);
                if (own <= 0) return null;
                return (double) (tuned ? stack.getMaxDamage() : own);
            }
            case MINING_SPEED -> {
                if (!(item instanceof TieredItem tiered) || !(item instanceof net.minecraft.world.item.DiggerItem)) return null;
                double own = tiered.getTier().getSpeed();
                return change == null ? own : Math.max(ItemStat.MINING_SPEED.min, Math.min(ItemStat.MINING_SPEED.max, change.apply(own)));
            }
            case MINING_LEVEL -> {
                if (!(item instanceof TieredItem tiered) || !(item instanceof net.minecraft.world.item.DiggerItem)) return null;
                return change == null ? (double) tiered.getTier().getLevel() : change.value();
            }
            case ENCHANTABILITY -> {
                int own = item.getEnchantmentValue(stack);
                if (own <= 0) return null;
                return (double) (tuned ? stack.getEnchantmentValue() : own);
            }
            default -> {
                return null;
            }
        }
    }

    private static String statNames() {
        StringBuilder b = new StringBuilder();
        for (ItemStat s : ItemStat.VALUES) b.append(b.length() == 0 ? "" : ", ").append(s.id);
        return b.toString();
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    /** For tests: the same lines {@code /itemstats info} prints, as a list. */
    public static List<String> infoLines(ItemStack stack) {
        List<String> out = new ArrayList<>();
        for (ItemStat stat : ItemStat.VALUES) {
            String own = own(stat, stack), now = shown(stat, stack);
            if (own != null || now != null) out.add(stat.id + " " + own + " " + now);
        }
        return out;
    }
}
