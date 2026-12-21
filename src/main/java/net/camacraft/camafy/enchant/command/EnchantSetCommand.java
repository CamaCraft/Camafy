package net.camacraft.camafy.enchant.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.enchant.EnchantControl;
import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.permission.Permissions;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceArgument;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Patch {@code enchant_command} (0.1.152): {@code /enchant <targets> <enchantment> [level]} sets the level of an
 * enchantment on the item each target holds in their main hand, where vanilla's only adds one. Level 0 takes the
 * enchantment off (from an enchanted book's stored enchantments too; a book left with none becomes a plain book). Any
 * other level is set exactly, replacing the level the item has, higher or lower. The compatibility check (the item can
 * take it, nothing on it excludes it: vanilla's, and Camafy's exclusive groups through {@code isCompatibleWith}) is
 * kept for adding an enchantment the item doesn't have, and skipped for changing the level of one it has. Any level
 * up to 255 is taken (0.1.158), past the enchantment's own maximum: 255 is the most an item's enchantment data holds.
 * A {@code max_level} rule of the enchantment rules ({@code camafy-enchantments.json}) that lowers an enchantment's
 * maximum still holds it there; a disabled one is refused, but may still be taken off. The level's suggestions are 0 to
 * the enchantment's maximum (lowered by such a rule). Each change is said in one line (added, changed from one level to
 * another, removed, already so, had none), a line per kind for several targets.
 *
 * <p>Vanilla's node is taken out of the command tree when commands are registered (a server start, {@code /reload},
 * single player too) and this one put in its place, with the same permission level (2, or the node
 * {@code camafy.command.enchant} from a permissions mod). No mixin: no other mod of the pack touches {@code /enchant}.
 * Switch: the patch, or {@code -Dcamafy.enchantCommand=false}.
 */
public final class EnchantSetCommand {
    public static final String PATCH = "enchant_command";
    /** The highest level the command sets: an item's enchantment data keeps 0 to 255 (0.1.158). */
    public static final int MAX_LEVEL = 255;

    private static final DynamicCommandExceptionType NOT_LIVING = new DynamicCommandExceptionType(
            name -> Component.translatable("commands.enchant.failed.entity", name));
    private static final DynamicCommandExceptionType NO_ITEM = new DynamicCommandExceptionType(
            name -> Component.translatable("commands.enchant.failed.itemless", name));
    private static volatile boolean installed;
    private static boolean warned;

    private EnchantSetCommand() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH) || "false".equals(System.getProperty("camafy.enchantCommand"))) return;
        forge.addListener(EventPriority.LOWEST, (RegisterCommandsEvent e) -> install(e.getDispatcher(), e.getBuildContext()));
    }

    /** Whether this {@code /enchant} is the running server's. */
    public static boolean active() {
        return installed;
    }

    /** Puts this {@code /enchant} in vanilla's place; false when vanilla's can't be taken out (it stays). */
    public static boolean install(CommandDispatcher<CommandSourceStack> d, CommandBuildContext build) {
        installed = false;
        if (!removeRoot(d.getRoot(), "enchant")) return false;
        d.register(Commands.literal("enchant").requires(Permissions.require(Camafy.MODID, "command.enchant", 2))
                .then(Commands.argument("targets", EntityArgument.entities())
                        .then(Commands.argument("enchantment", ResourceArgument.resource(build, Registries.ENCHANTMENT))
                                .executes(c -> run(c.getSource(), EntityArgument.getEntities(c, "targets"),
                                        ResourceArgument.getEnchantment(c, "enchantment"), 1))
                                .then(Commands.argument("level", IntegerArgumentType.integer(0, MAX_LEVEL)).suggests(LEVELS)
                                        .executes(c -> run(c.getSource(), EntityArgument.getEntities(c, "targets"),
                                                ResourceArgument.getEnchantment(c, "enchantment"), IntegerArgumentType.getInteger(c, "level")))))));
        installed = true;
        return true;
    }

    /** 0 to the enchantment's highest level here. */
    private static final SuggestionProvider<CommandSourceStack> LEVELS = (c, b) -> {
        int max = 5;
        try {
            max = highest(ResourceArgument.getEnchantment(c, "enchantment").value());
        } catch (CommandSyntaxException | RuntimeException ignored) {
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i <= max; i++) out.add(Integer.toString(i));
        return SharedSuggestionProvider.suggest(out, b);
    };

    /** The enchantment's own maximum, lowered by a cap of the enchantment rules. */
    static int highest(Enchantment e) {
        int max = e.getMaxLevel();
        if (EnchantControl.active()) max = Math.min(max, EnchantControl.cap(e));
        return Math.max(0, max);
    }

    @SuppressWarnings("unchecked")
    private static boolean removeRoot(RootCommandNode<CommandSourceStack> root, String name) {
        try {
            Field children = CommandNode.class.getDeclaredField("children");
            Field literals = CommandNode.class.getDeclaredField("literals");
            children.setAccessible(true);
            literals.setAccessible(true);
            ((Map<String, ?>) children.get(root)).remove(name);
            ((Map<String, ?>) literals.get(root)).remove(name);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                Camafy.LOGGER.warn("[Camafy] enchant_command: /enchant stays vanilla's, its node couldn't be replaced ({})", e.toString());
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ running it

    /** What happened to one item. */
    public enum Change {
        ADDED, REPLACED, REMOVED, ALREADY, HAD_NONE, INCOMPATIBLE
    }

    /** One item's change: what happened, the level it had (0: none), and whether a book was left plain. */
    public record Result(Change change, int before, boolean bookEmptied) {}

    private static int run(CommandSourceStack src, Collection<? extends Entity> targets, Holder<Enchantment> holder, int level)
            throws CommandSyntaxException {
        Enchantment e = holder.value();
        if (level > 0) {
            if (EnchantControl.active() && EnchantControl.disabled(e)) {
                throw new SimpleCommandExceptionType(Component.literal("That enchantment is disabled on this server (config/camafy-enchantments.json).")).create();
            }
            // past the enchantment's own maximum (0.1.158); only a rule that lowers it holds the command too
            int cap = EnchantControl.ruleCap(e);
            if (cap > 0 && level > cap) {
                throw new SimpleCommandExceptionType(Component.literal(level + " is higher than the maximum level of " + cap
                        + " this server allows for that enchantment (config/camafy-enchantments.json).")).create();
            }
        }
        boolean single = targets.size() == 1;
        int[] counts = new int[Change.values().length];
        int noItem = 0, notLiving = 0, emptied = 0;
        for (Entity target : targets) {
            if (!(target instanceof LivingEntity living)) {
                if (single) throw NOT_LIVING.create(target.getName().getString());
                notLiving++;
                continue;
            }
            ItemStack stack = living.getMainHandItem();
            if (stack.isEmpty()) {
                if (single) throw NO_ITEM.create(living.getName().getString());
                noItem++;
                continue;
            }
            MutableComponent itemName = stack.getHoverName().copy();
            Result r = apply(stack, e, level);
            if (r.bookEmptied()) {
                ItemStack plain = new ItemStack(Items.BOOK, stack.getCount());
                if (stack.hasCustomHoverName()) plain.setHoverName(stack.getHoverName());
                living.setItemInHand(InteractionHand.MAIN_HAND, plain);
                emptied++;
            }
            counts[r.change().ordinal()]++;
            if (single) {
                Component line = line(target, itemName, e, level, r);
                if (!changed(r.change())) throw new SimpleCommandExceptionType(line).create();
                src.sendSuccess(() -> line, true);
                return 1;
            }
        }
        int done = counts[Change.ADDED.ordinal()] + counts[Change.REPLACED.ordinal()] + counts[Change.REMOVED.ordinal()];
        Component summary = summary(e, level, counts, noItem, notLiving, emptied);
        if (done == 0) throw new SimpleCommandExceptionType(summary).create();
        src.sendSuccess(() -> summary, true);
        return done;
    }

    private static boolean changed(Change c) {
        return c == Change.ADDED || c == Change.REPLACED || c == Change.REMOVED;
    }

    /**
     * Sets {@code e} on {@code stack} to {@code level} (0 takes it off), in its enchantments or, on an enchanted book,
     * its stored ones; the order of the others and every other tag are kept. Public for the gametests.
     */
    public static Result apply(ItemStack stack, Enchantment e, int level) {
        boolean book = stack.is(Items.ENCHANTED_BOOK);
        String key = book ? "StoredEnchantments" : "Enchantments";
        ResourceLocation id = EnchantmentHelper.getEnchantmentId(e);
        CompoundTag tag = stack.getTag();
        ListTag list = tag != null && tag.contains(key, Tag.TAG_LIST) ? tag.getList(key, Tag.TAG_COMPOUND) : new ListTag();
        int first = -1, before = 0, copies = 0;
        for (int i = 0; i < list.size(); i++) {
            if (id != null && id.equals(EnchantmentHelper.getEnchantmentId(list.getCompound(i)))) {
                if (first < 0) {
                    first = i;
                    before = EnchantmentHelper.getEnchantmentLevel(list.getCompound(i));
                }
                copies++;
            }
        }
        if (level <= 0) {
            if (first < 0) return new Result(Change.HAD_NONE, 0, false);
            for (int i = list.size() - 1; i >= 0; i--) {
                if (id.equals(EnchantmentHelper.getEnchantmentId(list.getCompound(i)))) list.remove(i);
            }
            if (list.isEmpty()) {
                stack.removeTagKey(key);
                return new Result(Change.REMOVED, before, book);
            }
            return new Result(Change.REMOVED, before, false);
        }
        if (first >= 0) {
            if (before == level && copies == 1) return new Result(Change.ALREADY, before, false);
            EnchantmentHelper.setEnchantmentLevel(list.getCompound(first), level);
            for (int i = list.size() - 1; i > first; i--) {
                if (id.equals(EnchantmentHelper.getEnchantmentId(list.getCompound(i)))) list.remove(i);
            }
            return new Result(Change.REPLACED, before, false);
        }
        // a new one: the item must take it and nothing on it may exclude it
        if (book ? !e.isAllowedOnBooks() : !e.canEnchant(stack)) return new Result(Change.INCOMPATIBLE, 0, false);
        if (!EnchantmentHelper.isEnchantmentCompatible(EnchantmentHelper.getEnchantments(stack).keySet(), e)) return new Result(Change.INCOMPATIBLE, 0, false);
        if (id == null) return new Result(Change.INCOMPATIBLE, 0, false);
        list.add(EnchantmentHelper.storeEnchantment(id, level));
        stack.getOrCreateTag().put(key, list);
        return new Result(Change.ADDED, 0, false);
    }

    // ------------------------------------------------------------------ what is said

    private static Component levelName(int level) {
        // the game's own numerals go to 10; a resource pack or a mod (Vanilla Tweaks in the pack) may name the rest
        return level >= 1 ? Component.translatableWithFallback("enchantment.level." + level, Integer.toString(level)) : Component.literal(Integer.toString(level));
    }

    private static Component line(Entity target, MutableComponent item, Enchantment e, int level, Result r) {
        Component whose = Component.empty().append(target.getDisplayName()).append("'s ").append(item);
        return switch (r.change()) {
            case ADDED -> Component.literal("Added ").append(e.getFullname(level)).append(" to ").append(whose).append(".");
            case REPLACED -> Component.literal("Changed ").append(Component.translatable(e.getDescriptionId())).append(" on ").append(whose)
                    .append(" from ").append(levelName(r.before())).append(" to ").append(levelName(level)).append(".");
            case REMOVED -> Component.literal("Removed ").append(e.getFullname(r.before())).append(" from ").append(whose)
                    .append(r.bookEmptied() ? ": it is a plain book now." : ".");
            case ALREADY -> Component.empty().append(whose).append(" already has ").append(e.getFullname(level)).append(".");
            case HAD_NONE -> Component.empty().append(whose).append(" has no ").append(Component.translatable(e.getDescriptionId())).append(" to remove.");
            case INCOMPATIBLE -> Component.empty().append(whose).append(" can't take ").append(Component.translatable(e.getDescriptionId()))
                    .append(" (the item, or an enchantment it has, doesn't allow it).");
        };
    }

    private static Component summary(Enchantment e, int level, int[] counts, int noItem, int notLiving, int emptied) {
        MutableComponent out = Component.empty().append(level > 0 ? e.getFullname(level) : Component.translatable(e.getDescriptionId())).append(": ");
        List<String> parts = new ArrayList<>();
        part(parts, counts[Change.ADDED.ordinal()], "added to %d item", "added to %d items");
        part(parts, counts[Change.REPLACED.ordinal()], "changed on %d item", "changed on %d items");
        part(parts, counts[Change.REMOVED.ordinal()], "removed from %d item", "removed from %d items");
        part(parts, emptied, "%d book left plain", "%d books left plain");
        part(parts, counts[Change.ALREADY.ordinal()], "%d already so", "%d already so");
        part(parts, counts[Change.HAD_NONE.ordinal()], "%d had none", "%d had none");
        part(parts, counts[Change.INCOMPATIBLE.ordinal()], "%d couldn't take it", "%d couldn't take it");
        part(parts, noItem, "%d held nothing", "%d held nothing");
        part(parts, notLiving, "%d can't hold an item", "%d can't hold an item");
        return out.append(parts.isEmpty() ? "nothing to do" : String.join(", ", parts)).append(".");
    }

    private static void part(List<String> parts, int n, String one, String many) {
        if (n > 0) parts.add(String.format(n == 1 ? one : many, n));
    }
}
