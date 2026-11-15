package net.camacraft.camafy.compat.multimine;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Holds Multimine's progress packets to what the server can check (0.1.96; switch {@code -Dcamafy.multimineGuard=false}).
 *
 * <p>Multimine's client reports how far it has dug a block ({@code PartialBlockPacket}: a position and a progress from 0
 * to 1), and Multimine's server keeps the higher of the old and the reported progress and breaks the block through
 * {@code ServerPlayerGameMode.destroyBlock} once it reaches 1. Nothing there is checked: a client could name a block at
 * any distance (and the server read it, loading or generating its chunk), claim 1 at once (instant mining of anything,
 * bedrock included, since {@code destroyBlock} does not ask the block's hardness), and dig through walls it cannot see
 * past. Claims and protection mods still had their say, through Forge's break event.
 *
 * <p>Refused outright: a progress that is not a finite number from 0 up; a spectator or dead player; a block whose chunk
 * is not loaded (read from the loaded chunk only, never by a loading call); a block out of the player's reach (eye to
 * block centre, the block reach attribute plus 1.5, both taken out of a ship's shipyard to the world first); a block that
 * cannot be dug ({@code getDestroyProgress} 0: bedrock, barriers). Held back: the progress may rise no faster than the
 * player could dig the block by hand with what they hold now: each player has a budget of digging time that fills by one
 * tick each server tick up to one second, and a packet spends what it digs at 15 percent faster than by hand (the
 * client's and the server's ticks do not line up). The client sends a packet every tick while the player digs, so an
 * honest player keeps a full budget; a client claiming more is held to 15 percent over hand speed. Creative players pass
 * as they are.
 *
 * <p><b>Digging together</b> (0.1.96; switch {@code -Dcamafy.multimineTeamwork=false}). Multimine's server keeps the
 * highest progress anyone reports, not the sum, so two players on one block dug it no faster than one. With teamwork on
 * the server works the progress out itself: a packet only says the player is digging that block, and the server adds
 * what that player digs by hand in the ticks since their previous packet on it (their own
 * {@code getDestroyProgress}, at most five ticks at once, and spent from the same budget) to the block's progress as
 * Multimine holds it. Two players dig a block in about half the time, three in a third, each at their own speed with
 * what they hold; a number claimed by a client is never taken. Multimine's own client already raises each player's
 * crack to the shared progress, so everyone sees the block give way together. Should Multimine's record of a block ever
 * be unreadable, the guard falls back to holding the claimed progress as above.
 */
public final class MultiMineGuard {
    private static final Logger LOG = LogUtils.getLogger();
    private static final double REACH_PADDING = 1.5;
    private static final double MAX_CREDIT_TICKS = 20;
    private static final float SPEED_ALLOWANCE = 1.15F;
    private static final long FORGET_AFTER_TICKS = 20L * 60 * 10;
    private static final boolean TEAMWORK = !"false".equals(System.getProperty("camafy.multimineTeamwork"));
    /** The most ticks of digging one packet may stand for (a client that missed a few ticks). */
    private static final long MAX_TICKS_PER_PACKET = 5;
    /** Logs every packet's decision ({@code -Dcamafy.multimineTrace=true}), for finding out why a block is slow to give. */
    private static final boolean TRACE = Boolean.getBoolean("camafy.multimineTrace");

    /** The progress this guard let through per block (level and position), and when it last changed. */
    private static final Map<String, Map<Long, Accepted>> ACCEPTED = new HashMap<>();
    /** Each player's digging budget. */
    private static final Map<ServerPlayer, Budget> PLAYERS = new WeakHashMap<>();
    /** The block each player last sent a packet for, their client's progress on it then, and when. */
    private static final Map<ServerPlayer, Digging> DIGGING = new WeakHashMap<>();
    private static int calls;
    @Nullable private static Field lists;
    @Nullable private static Method getPos, getProgress;
    private static boolean unreadable;

    private record Accepted(float progress, long tick) {}

    private static final class Digging {
        String level = "";
        long pos;
        long tick = Long.MIN_VALUE;
    }

    /** Ticks of digging a player may still claim, when it was last filled, and when a refusal was last logged. */
    private static final class Budget {
        double credit = MAX_CREDIT_TICKS;
        long filled = Long.MIN_VALUE;
        long logged = Long.MIN_VALUE;

        void fill(long now) {
            if (filled != Long.MIN_VALUE) credit = Math.min(MAX_CREDIT_TICKS, credit + Math.max(0, now - filled));
            filled = now;
        }
    }

    private MultiMineGuard() {}

    /** Why the packet is refused, or null when it may go on. */
    @Nullable
    public static String refusal(ServerPlayer player, int x, int y, int z, float progress) {
        if (!Float.isFinite(progress) || progress < 0) return "a progress of " + progress;
        if (player.isSpectator() || !player.isAlive()) return "a spectator or dead player";
        ServerLevel level = player.serverLevel();
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = loadedState(level, pos);
        if (state == null) return "a block whose chunk is not loaded (" + x + " " + y + " " + z + ")";
        Vec3 eye = Ships.toWorld(level, player.getEyePosition());
        Vec3 block = Ships.toWorld(level, Vec3.atCenterOf(pos));
        double reach = player.getBlockReach() + REACH_PADDING;
        double distance = eye.distanceTo(block);
        if (distance > reach) return String.format("a block %.1f blocks away (reach %.1f)", distance, reach);
        if (!player.isCreative() && !state.isAir() && state.getDestroyProgress(player, level, pos) <= 0) {
            return "a block that cannot be dug (" + state.getBlock() + ")";
        }
        return null;
    }

    /** Refuses the packet when {@link #refusal} says so, and logs it now and then. */
    public static boolean refuse(ServerPlayer player, int x, int y, int z, float progress) {
        String why = refusal(player, x, y, z, progress);
        if (why == null) return false;
        long now = player.server.getTickCount();
        Budget budget = PLAYERS.computeIfAbsent(player, p -> new Budget());
        if (budget.logged == Long.MIN_VALUE || now - budget.logged >= 20L * 60) {
            budget.logged = now;
            LOG.warn("Camafy: refused a Multimine packet from {}: {} (more are refused quietly for a minute; -Dcamafy.multimineGuard=false to stop checking)",
                    player.getGameProfile().getName(), why);
        }
        return true;
    }

    /**
     * The progress Multimine may take from this packet. With teamwork: the block's progress as Multimine holds it plus
     * what this player dug since their previous packet on it. Without: the claimed one, held to what the player's digging
     * budget covers. A refused packet is cancelled elsewhere and passes here unchanged. {@code multimineServer} is
     * Multimine's server object (its record of the blocks being dug).
     */
    public static float allowed(Object multimineServer, ServerPlayer player, int x, int y, int z, float claimed) {
        if (player.isCreative() || refusal(player, x, y, z, claimed) != null) return claimed;
        ServerLevel level = player.serverLevel();
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = loadedState(level, pos);
        if (state == null || state.isAir()) return claimed;
        float rate = state.getDestroyProgress(player, level, pos);
        long now = player.server.getTickCount();
        Budget budget = PLAYERS.computeIfAbsent(player, p -> new Budget());
        budget.fill(now);
        if (TEAMWORK) {
            Float shared = multimineProgress(multimineServer, level, pos);
            if (shared != null) return together(player, level, pos, rate, claimed, shared, budget, now);
        }
        Map<Long, Accepted> blocks = ACCEPTED.computeIfAbsent(level.dimension().location().toString(), k -> new HashMap<>());
        Accepted record = blocks.get(pos.asLong());
        float before = record == null || now - record.tick() > FORGET_AFTER_TICKS ? 0F : record.progress();
        double perTick = (double) rate * SPEED_ALLOWANCE;
        float result = (float) Math.min(claimed, before + perTick * budget.credit);
        if (result > before) budget.credit = Math.max(0, budget.credit - (result - before) / perTick);
        if (result >= 1F) blocks.remove(pos.asLong());
        else if (result > before) blocks.put(pos.asLong(), new Accepted(result, now));
        if (++calls % 4096 == 0) forgetOld(now);
        return result;
    }

    /** Teamwork: the block's progress plus this player's own digging since their previous packet on it. */
    private static float together(ServerPlayer player, ServerLevel level, BlockPos pos, float rate, float claimed, float shared,
                                  Budget budget, long now) {
        Digging d = DIGGING.computeIfAbsent(player, p -> new Digging());
        String where = level.dimension().location().toString();
        // The client's number is not taken, not even to tell whether it went up: Multimine's client sends a packet only
        // while its digging progresses, and keeps sending 1 once its own count is full, which may be before the shared
        // progress (a tick or two behind) is.
        boolean same = d.pos == pos.asLong() && d.level.equals(where) && now - d.tick <= MAX_TICKS_PER_PACKET;
        long ticks = same ? Math.min(MAX_TICKS_PER_PACKET, now - d.tick) : 1;
        d.level = where;
        d.pos = pos.asLong();
        d.tick = now;
        if (ticks <= 0) {
            if (TRACE) trace(player, pos, claimed, shared, same, ticks, budget.credit, shared);
            return shared;   // a second packet in the same tick: Multimine keeps what it has
        }
        double spent = Math.min(ticks, budget.credit);
        budget.credit -= spent;
        float result = (float) Math.min(1.0, shared + rate * spent);
        if (TRACE) trace(player, pos, claimed, shared, same, ticks, budget.credit, result);
        return result;
    }

    private static void trace(ServerPlayer player, BlockPos pos, float claimed, float shared, boolean same, long ticks, double credit, float result) {
        LOG.info("Camafy Multimine trace: {} at {} claimed {} shared {} same {} ticks {} credit {} gives {}",
                player.getGameProfile().getName(), pos.toShortString(), claimed, shared, same, ticks, String.format("%.1f", credit), result);
    }

    /** Multimine's progress on a block (0 when it holds none), or null when its record cannot be read. */
    @Nullable
    private static Float multimineProgress(Object server, ServerLevel level, BlockPos pos) {
        if (unreadable || server == null) return null;
        try {
            if (lists == null) {
                Field f = server.getClass().getDeclaredField("partiallyMinedBlocksListByDimension");
                f.setAccessible(true);
                lists = f;
            }
            Object byLevel = lists.get(server);
            if (!(byLevel instanceof Map<?, ?> map)) return 0F;
            Object list = map.get(level.dimension());
            if (!(list instanceof List<?> blocks)) return 0F;
            for (Object b : blocks) {
                if (getPos == null || getProgress == null) {
                    getPos = b.getClass().getMethod("getPos");
                    getProgress = b.getClass().getMethod("getProgress");
                }
                if (pos.equals(getPos.invoke(b))) return (Float) getProgress.invoke(b);
            }
            return 0F;
        } catch (ReflectiveOperationException | RuntimeException e) {
            unreadable = true;
            LOG.warn("Camafy: Multimine's record of the blocks being dug could not be read ({}); digging together is off, the progress is held to hand speed instead", e.toString());
            return null;
        }
    }

    @Nullable
    private static BlockState loadedState(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) return null;
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    private static void forgetOld(long now) {
        for (Map<Long, Accepted> blocks : ACCEPTED.values()) {
            for (Iterator<Accepted> it = blocks.values().iterator(); it.hasNext(); ) {
                if (now - it.next().tick() > FORGET_AFTER_TICKS) it.remove();
            }
        }
    }
}
