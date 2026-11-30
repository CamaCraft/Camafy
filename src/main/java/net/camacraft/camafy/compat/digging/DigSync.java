package net.camacraft.camafy.compat.digging;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.mixin.digging.ServerPlayerGameModeDigAccessor;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/**
 * Digging a block that stays when it is broken, with Multimine (patch {@code multimine_digging}, 0.1.138; switch
 * {@code -Dcamafy.digSync=false}, read at every use so a test can flip it).
 *
 * <p>HT's TreeChop turns the break of a log into a chop: the block stays, as a chopped log one step thinner. The game and
 * Multimine both take a finished break to mean the block is gone, and three clocks drifted apart on such a block: the
 * client's own progress (the cracks, Jade's bar), Multimine's shared progress (which its client copies into the game's
 * when it is ahead) and the server's check of a finished dig (counted from the dig's start packet, with a delayed break
 * when the client finished early). Kept in step here:
 * <ul>
 * <li>When a block is broken (Forge's break event not cancelled) or chopped (TreeChop's {@code FinishChopEvent}), any
 * record Multimine holds of it ends and its clients are told so: a record left at 0.9 after a chop let the next chop of
 * the same log finish in two ticks, without cracks.</li>
 * <li>Every other dig of that block the server is following ends with it, and a break it still owed for it (the game's
 * delayed break, scheduled when a client finished before the server's count) is dropped: that one landed in the middle
 * of the next dig, a chop the player had not finished. A dig that ended this way breaks nothing when its client's
 * finish arrives (Multimine's own break and the client's finish no longer chop twice).</li>
 * <li>A dig that resumes progress Multimine holds (the player let go and dug on) is counted from that progress by the
 * game's own check, so its finish breaks the block at once instead of on the game's clock later.</li>
 * </ul>
 * The client half (a fresh start for every dig of a block that stayed, Multimine's refused records leaving no cracks) is
 * in {@code mixin.client.digging}. Cost: one map lookup per break event and per start or stop packet; nothing per tick.
 */
public final class DigSync {
    public static final String PATCH = "multimine_digging";
    private static final Logger LOG = LogUtils.getLogger();
    private static boolean multimine;
    /** Progress a dig resumed from Multimine, as ticks of the player's digging, until its stop packet. */
    private static final Map<ServerPlayer, Credit> CREDITS = new WeakHashMap<>();
    /** Counts for {@code /camafy patches} and the harness: Multimine records ended, digs ended, owed breaks dropped, resumed digs credited. */
    public static int recordsEnded, digsEnded, delayedDropped, credited;
    private static Method chopLevel, chopPos;

    private record Credit(Level level, long pos, int ticks) {}

    private DigSync() {}

    /** Whether the patch acts now (its switch is read each time, so a test can flip it). */
    public static boolean on() {
        return Patches.isOn(PATCH) && !"false".equals(System.getProperty("camafy.digSync"));
    }

    @SuppressWarnings("unchecked")
    public static void init(IEventBus bus) {
        if (!Patches.isOn(PATCH)) return;
        multimine = ModList.get().isLoaded("multimine");
        bus.addListener(EventPriority.LOWEST, false, BlockEvent.BreakEvent.class, DigSync::onBreak);
        bus.addListener(EventPriority.LOWEST, false, PlayerInteractEvent.LeftClickBlock.class, DigSync::onLeftClick);
        if (ModList.get().isLoaded("treechop")) {
            try {
                Class<?> chop = Class.forName("ht.treechop.api.ChopEvent");
                chopLevel = chop.getMethod("getLevel");
                chopPos = chop.getMethod("getChoppedBlockPos");
                Class<? extends Event> finish = Class.forName("ht.treechop.api.ChopEvent$FinishChopEvent").asSubclass(Event.class);
                bus.addListener(EventPriority.LOWEST, false, (Class<Event>) finish, (Consumer<Event>) DigSync::onChopped);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                LOG.warn("Camafy: HT's TreeChop's chop event could not be found ({}); chops end Multimine's records only through the break event", e.toString());
            }
        }
    }

    private static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && on()) ended(level, event.getPos());
    }

    private static void onChopped(Event event) {
        if (chopLevel == null || !on()) return;
        try {
            if (chopLevel.invoke(event) instanceof ServerLevel level && chopPos.invoke(event) instanceof BlockPos pos) ended(level, pos);
        } catch (ReflectiveOperationException | RuntimeException e) {
            chopLevel = null;
            LOG.warn("Camafy: HT's TreeChop's chop event could not be read ({})", e.toString());
        }
    }

    /** The block at {@code pos} was broken or chopped: every dig of it, and Multimine's record of it, ends. */
    static void ended(ServerLevel level, BlockPos pos) {
        if (multimine && MultiMineRecords.end(level, pos)) recordsEnded++;
        for (ServerPlayer p : level.players()) {
            ServerPlayerGameModeDigAccessor gm = (ServerPlayerGameModeDigAccessor) p.gameMode;
            if (gm.camafy$isDestroyingBlock() && pos.equals(gm.camafy$destroyPos())) {
                // vanilla compares the stop packet's block with this one: the dig's finish now breaks nothing
                gm.camafy$setDestroyingBlock(false);
                gm.camafy$setDestroyPos(BlockPos.ZERO);
                level.destroyBlockProgress(p.getId(), pos, -1);
                digsEnded++;
            }
            if (gm.camafy$hasDelayedDestroy() && pos.equals(gm.camafy$delayedDestroyPos())) {
                gm.camafy$setHasDelayedDestroy(false);
                delayedDropped++;
            }
            Credit c = CREDITS.get(p);
            if (c != null && c.pos() == pos.asLong()) CREDITS.remove(p);
        }
    }

    private static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level) || !on()) return;
        switch (event.getAction()) {
            case START -> {
                CREDITS.remove(player);
                if (!multimine || player.isCreative()) return;
                BlockPos pos = event.getPos();
                float held = MultiMineRecords.progress(level, pos);
                if (held <= 0F) return;
                BlockState state = level.getBlockState(pos);
                float rate = state.isAir() ? 0F : state.getDestroyProgress(player, level, pos);
                if (rate <= 0F) return;
                int ticks = (int) Math.floor(Math.min(1.0, held) / rate);
                if (ticks > 0) CREDITS.put(player, new Credit(level, pos.asLong(), ticks));
            }
            case STOP -> {
                Credit c = CREDITS.remove(player);
                if (c == null || c.level() != level || c.pos() != event.getPos().asLong()) return;
                ServerPlayerGameModeDigAccessor gm = (ServerPlayerGameModeDigAccessor) player.gameMode;
                if (!event.getPos().equals(gm.camafy$destroyPos())) return;
                // the game's check below counts from the dig's start: the progress Multimine held counts as dug before it
                gm.camafy$setDestroyProgressStart(gm.camafy$destroyProgressStart() - c.ticks());
                credited++;
            }
            case ABORT -> CREDITS.remove(player);
            default -> {
            }
        }
    }
}
