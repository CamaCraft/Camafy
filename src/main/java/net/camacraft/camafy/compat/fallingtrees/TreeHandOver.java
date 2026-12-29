package net.camacraft.camafy.compat.fallingtrees;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * HT's TreeChop and Falling Trees 1.x together (patch {@code fallingtrees_treechop}): a tree is chopped through log by log,
 * and at the last chop it falls over.
 *
 * <p>Falling Trees 0.13 did this itself. Its rewrite no longer knows TreeChop: the last chop broke the whole tree into items,
 * and a log broken without chopping it felled the tree at once. With the patch a log TreeChop can chop doesn't fell a tree
 * for Falling Trees, nor does it dig slower the bigger its tree is. TreeChop says when a tree is chopped through
 * ({@code ChopEvent.BeforeFellEvent}); Falling Trees then fells what stands on the cut, and TreeChop clears the stump.
 *
 * <p>While it does, it judges the tree a little differently than on its own:
 * <ul>
 * <li>The tree is what stands on the cut, sideways and up as far as logs touch, however high, and all that TreeChop counted
 * in: it would break what is left of that into items. Falling Trees' own search goes 32 blocks far, and down as well: in a
 * dense wood down the next trunk and on to the one after that, until there were too many logs to fell.</li>
 * <li>Chopped logs are the ground the tree stood on, not something built into it.</li>
 * <li>A trunk three logs wide is no floor somebody built.</li>
 * <li>Sneaking doesn't matter, nor what is left of the axe: the choice was made with the chops. An axe falls short of no
 * tree, and keeps its last use.</li>
 * </ul>
 * A tree Falling Trees finds too big, or takes for a building, is left standing with one log chopped through. Any other
 * reason of its (a picture on the trunk, no leaves) leaves the tree to TreeChop, which breaks it as it does alone.
 *
 * @since 0.1.170
 */
public final class TreeHandOver {
    public static final String PATCH = "fallingtrees_treechop";
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation CHOPPED_LOG = new ResourceLocation("treechop", "chopped_log");
    /** What the last chop still takes from the axe after the fall: TreeChop's wear, and the game's own for the log broken. */
    private static final int LAST_CHOP = 2;
    /** How far up the cut may go through logs chopped before. */
    private static final int HIGHEST_CUT = 32;

    /** The thread on which a chopped tree is being handed over. */
    @Nullable private static volatile Thread handing;
    /** Who chopped the tree being handed over, and the logs TreeChop counts as that tree. */
    @Nullable private static Player feller;
    private static List<BlockPos> counted = List.of();
    /** Falling Trees' reason not to fell it. */
    @Nullable private static String refusal;
    /** How many trees fell this way, and how many were left standing (tests). */
    public static int felled, leftStanding;

    private static boolean ready;
    private static MethodHandle eventLevel, eventPlayer, eventPos, eventFell, fellTree, treeLogs; // TreeChop's event
    private static MethodHandle isChoppable, treeChop, treeChopEnabled; // TreeChop's rules
    private static MethodHandle fellers, breaking, breakOf; // Falling Trees' own answer to a broken log
    private static MethodHandle classOf, isLogClass, mostLogs, found; // its search for a tree's logs
    private static MethodHandle refusalReason;
    private static Class<?> refused;
    @Nullable private static Object ground;
    private static Class<?> blockClass;

    private TreeHandOver() {}

    @SuppressWarnings("unchecked")
    public static void init(IEventBus bus) {
        ModList mods = ModList.get();
        if (!Patches.isOn(PATCH) || !mods.isLoaded("treechop") || !mods.isLoaded("fallingtrees")) return;
        ClassLoader loader = TreeHandOver.class.getClassLoader();
        Class<?> treeFeller;
        try {
            treeFeller = Class.forName("dev.pandasystems.fallingtrees.tree.TreeFeller", false, loader);
        } catch (ClassNotFoundException e) {
            return; // 0.13 and older take over from TreeChop themselves
        }
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> event = Class.forName("ht.treechop.api.ChopEvent", false, loader);
            eventLevel = lookup.findVirtual(event, "getLevel", MethodType.methodType(Level.class));
            eventPlayer = lookup.findVirtual(event, "getPlayer", MethodType.methodType(Player.class));
            eventPos = lookup.findVirtual(event, "getChoppedBlockPos", MethodType.methodType(BlockPos.class));
            Class<?> beforeFell = Class.forName("ht.treechop.api.ChopEvent$BeforeFellEvent", false, loader);
            Class<?> fellData = Class.forName("ht.treechop.api.FellData", false, loader), treeData = Class.forName("ht.treechop.api.TreeData", false, loader);
            eventFell = lookup.findVirtual(beforeFell, "getFellData", MethodType.methodType(fellData));
            fellTree = lookup.findVirtual(fellData, "getTree", MethodType.methodType(treeData));
            treeLogs = lookup.findVirtual(treeData, "streamLogs", MethodType.methodType(Stream.class));
            isChoppable = lookup.findStatic(Class.forName("ht.treechop.common.chop.ChopUtil", false, loader), "isBlockChoppable",
                    MethodType.methodType(boolean.class, Level.class, BlockPos.class));
            Class<?> config = Class.forName("ht.treechop.common.config.ConfigHandler", false, loader);
            Class<?> common = Class.forName("ht.treechop.common.config.ConfigHandler$Common", false, loader);
            treeChop = lookup.findStaticGetter(config, "COMMON", common);
            treeChopEnabled = lookup.findGetter(common, "enabled", ForgeConfigSpec.BooleanValue.class);

            Class<?> context = Class.forName("dev.pandasystems.pandalib.core.event.ServerPlayerBlockBreakEventContext", false, loader);
            fellers = lookup.findStaticGetter(treeFeller, "INSTANCE", treeFeller);
            breaking = lookup.findConstructor(context, MethodType.methodType(void.class, LevelAccessor.class, Player.class, BlockPos.class,
                    BlockState.class, BlockEntity.class, boolean.class));
            breakOf = lookup.findStatic(treeFeller, "access$onBeforeBlockBreak", MethodType.methodType(void.class, treeFeller, context));
            refused = Class.forName("dev.pandasystems.fallingtrees.tree.analysis.TreeAnalysis$Reject", false, loader);
            refusalReason = lookup.findVirtual(refused, "getReason",
                    MethodType.methodType(Class.forName("dev.pandasystems.fallingtrees.tree.analysis.RejectReason", false, loader)));
            blockClass = Class.forName("dev.pandasystems.fallingtrees.tree.analysis.BlockClass", false, loader);
            classOf = lookup.findVirtual(Class.forName("dev.pandasystems.fallingtrees.tree.analysis.TreeWorld", false, loader), "classify",
                    MethodType.methodType(blockClass, long.class));
            isLogClass = lookup.findVirtual(blockClass, "isLog", MethodType.methodType(boolean.class));
            mostLogs = lookup.findVirtual(Class.forName("dev.pandasystems.fallingtrees.tree.analysis.AnalysisParams", false, loader), "getMaxTrunkBlocks",
                    MethodType.methodType(int.class));
            found = lookup.findConstructor(Class.forName("dev.pandasystems.fallingtrees.tree.analysis.TrunkGraph$Flood", false, loader),
                    MethodType.methodType(void.class, LinkedHashSet.class, boolean.class));

            bus.addListener(EventPriority.LOWEST, false, (Class<Event>) beforeFell.asSubclass(Event.class), (Consumer<Event>) TreeHandOver::choppedThrough);
            ready = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.warn("Camafy: Falling Trees and TreeChop don't work together, one of them has changed ({}). Patch: {}", e.toString(), PATCH);
        }
    }

    private static boolean on() {
        return ready && Patches.isOn(PATCH);
    }

    /** Whether Falling Trees is felling a chopped tree on this thread right now. */
    public static boolean handing() {
        return handing != null && handing == Thread.currentThread();
    }

    /** Whether the block is TreeChop's to chop, so breaking or digging it says nothing about its tree. */
    public static boolean isTreeChops(Level level, BlockPos pos) {
        if (!on() || handing()) return false;
        try {
            return enabled() && (boolean) isChoppable.invoke(level, pos);
        } catch (Throwable e) {
            return failed(e);
        }
    }

    /** What Falling Trees takes a chopped log for while it fells the tree above: the ground it stood on. Null for any other block. */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object asGround(BlockState state) {
        if (!handing() || !isChopped(state)) return null;
        if (ground == null) ground = Enum.valueOf((Class) blockClass, "GROUND");
        return ground;
    }

    /**
     * The logs of the tree being handed over, as Falling Trees' search answers them: from {@code cut} sideways and up as far as
     * they touch, and what else TreeChop counted in from there up. Null while none is handed over.
     *
     * @param world  Falling Trees' view of the blocks (its {@code TreeWorld})
     * @param params its settings for this tree ({@code AnalysisParams})
     */
    @Nullable
    public static Object logs(Object world, long cut, Object params) {
        if (!handing()) return null;
        try {
            int most = (int) mostLogs.invoke(params);
            LinkedHashSet<Long> logs = new LinkedHashSet<>();
            Queue<Long> open = new ArrayDeque<>();
            logs.add(cut);
            open.add(cut);
            for (BlockPos pos : counted) if (pos.getY() >= BlockPos.getY(cut)) add(world, pos.asLong(), logs, open);
            while (!open.isEmpty() && logs.size() <= most) {
                long log = open.poll();
                for (int y = 0; y <= 1; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) add(world, BlockPos.offset(log, x, y, z), logs, open);
            }
            return found.invoke(logs, logs.size() > most);
        } catch (Throwable e) {
            failed(e);
            return null;
        }
    }

    private static void add(Object world, long pos, Set<Long> logs, Queue<Long> open) throws Throwable {
        if (!logs.contains(pos) && (boolean) isLogClass.invoke(classOf.invoke(world, pos))) {
            logs.add(pos);
            open.add(pos);
        }
    }

    /** How much the fall of a tree wears the axe it was chopped with: never so much that it breaks. */
    public static int wear(int uses) {
        if (!handing() || feller == null) return uses;
        ItemStack axe = feller.getMainHandItem();
        return Math.max(0, Math.min(uses, axe.getMaxDamage() - axe.getDamageValue() - LAST_CHOP - 1));
    }

    /** What Falling Trees made of the tree being handed over. */
    public static void judged(@Nullable Object analysis) {
        if (!handing() || !refused.isInstance(analysis)) return;
        try {
            refusal = ((Enum<?>) refusalReason.invoke(analysis)).name();
        } catch (Throwable e) {
            failed(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void choppedThrough(Event event) {
        if (!on()) return;
        try {
            if (!((Level) eventLevel.invoke(event) instanceof ServerLevel level) || !((Player) eventPlayer.invoke(event) instanceof ServerPlayer player)) return;
            BlockPos from = overTheCut(level, (BlockPos) eventPos.invoke(event));
            if (from == null) return;
            refusal = null;
            feller = player;
            counted = ((Stream<BlockPos>) treeLogs.invoke(fellTree.invoke(eventFell.invoke(event)))).toList();
            handing = Thread.currentThread();
            try {
                breakOf.invoke(fellers.invoke(), breaking.invoke((LevelAccessor) level, (Player) player, from, level.getBlockState(from),
                        level.getBlockEntity(from), false));
            } finally {
                handing = null;
                feller = null;
                counted = List.of();
            }
            if (!isLog(level, from)) {
                felled++;
            } else if ("TOO_BIG".equals(refusal) || "BUILT_STRUCTURE".equals(refusal)) {
                leftStanding++;
                event.setCanceled(true);
            }
        } catch (Throwable e) {
            failed(e);
        }
    }

    /**
     * The lowest log of the tree over the cut: straight up through what is chopped already, and where the trunk bends there,
     * the nearest log beside or above. Null where nothing stands on the cut.
     */
    @Nullable
    private static BlockPos overTheCut(Level level, BlockPos chopped) throws Throwable {
        BlockPos top = chopped, up = chopped.above();
        while (isChopped(level.getBlockState(up)) && up.getY() - chopped.getY() < HIGHEST_CUT) {
            top = up;
            up = up.above();
        }
        if (isLog(level, up)) return up;
        BlockPos nearest = null;
        for (BlockPos at : BlockPos.betweenClosed(top.offset(-1, 0, -1), top.offset(1, 1, 1))) {
            if ((nearest == null || at.distSqr(up) < nearest.distSqr(up)) && isLog(level, at)) nearest = at.immutable();
        }
        return nearest;
    }

    /** A log nobody has chopped yet. */
    private static boolean isLog(Level level, BlockPos pos) throws Throwable {
        return !isChopped(level.getBlockState(pos)) && (boolean) isChoppable.invoke(level, pos);
    }

    private static boolean isChopped(BlockState state) {
        return CHOPPED_LOG.equals(ForgeRegistries.BLOCKS.getKey(state.getBlock()));
    }

    private static boolean enabled() throws Throwable {
        return ((ForgeConfigSpec.BooleanValue) treeChopEnabled.invoke(treeChop.invoke())).get();
    }

    /** Both mods go on as they do alone. */
    private static boolean failed(Throwable e) {
        if (ready) LOG.warn("Camafy: Falling Trees can't take chopped trees over from TreeChop. Patch: {}", PATCH, e);
        ready = false;
        return false;
    }
}
