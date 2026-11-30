package net.camacraft.camafy.compat.digging;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Multimine's server record of the blocks being dug, read and ended by reflection (Multimine is not a dependency): its
 * {@code MultiMineServer} keeps a list of partly dug blocks per dimension (position, progress) and a regrowth queue.
 * Server thread only. Should Multimine change, the first failure is logged once and everything here answers "nothing".
 */
final class MultiMineRecords {
    private static final Logger LOG = LogUtils.getLogger();
    private static boolean failed;
    @Nullable private static Method instance, getPos, getProgress, sendDelete;
    @Nullable private static Field lists, queues;

    private MultiMineRecords() {}

    @Nullable
    private static Object server() {
        if (failed) return null;
        try {
            if (instance == null) {
                Class<?> c = Class.forName("atomicstryker.multimine.common.MultiMineServer");
                Method m = c.getMethod("instance");
                Field l = c.getDeclaredField("partiallyMinedBlocksListByDimension");
                Field q = c.getDeclaredField("blockRegenQueuesByDimension");
                Class<?> block = Class.forName("atomicstryker.multimine.common.PartiallyMinedBlock");
                Method send = c.getDeclaredMethod("sendPartiallyMinedBlockDeleteCommandToAllPlayers", block);
                l.setAccessible(true);
                q.setAccessible(true);
                send.setAccessible(true);
                getPos = block.getMethod("getPos");
                getProgress = block.getMethod("getProgress");
                lists = l;
                queues = q;
                sendDelete = send;
                instance = m;
            }
            return instance.invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            LOG.warn("Camafy: Multimine's record of the blocks being dug could not be read ({}); digs of blocks that stay are no longer kept in step with it", e.toString());
            return null;
        }
    }

    @Nullable
    private static List<?> list(Object server, ServerLevel level) throws ReflectiveOperationException {
        Object byLevel = lists.get(server);
        if (!(byLevel instanceof Map<?, ?> map)) return null;
        return map.get(level.dimension()) instanceof List<?> l ? l : null;
    }

    /** Multimine's progress on the block, or 0 when it holds none. */
    static float progress(ServerLevel level, BlockPos pos) {
        Object server = server();
        if (server == null) return 0F;
        try {
            List<?> blocks = list(server, level);
            if (blocks == null) return 0F;
            for (Object b : blocks) {
                if (pos.equals(getPos.invoke(b))) return (Float) getProgress.invoke(b);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
        }
        return 0F;
    }

    /**
     * Ends Multimine's record of the block, if it holds one: out of its list and its regrowth queue, and its clients
     * told to forget the block (Multimine's own removal packet, which also takes the block's crack away). True when a
     * record was ended.
     */
    static boolean end(ServerLevel level, BlockPos pos) {
        Object server = server();
        if (server == null) return false;
        try {
            List<?> blocks = list(server, level);
            if (blocks == null || blocks.isEmpty()) return false;
            Object found = null;
            for (Iterator<?> it = blocks.iterator(); it.hasNext(); ) {
                Object b = it.next();
                if (pos.equals(getPos.invoke(b))) {
                    found = b;
                    it.remove();
                    break;
                }
            }
            if (found == null) return false;
            if (queues.get(server) instanceof Map<?, ?> byLevel && byLevel.get(level.dimension()) instanceof Collection<?> queue) {
                queue.remove(found);
            }
            sendDelete.invoke(server, found);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable e) {
        if (failed) return;
        failed = true;
        LOG.warn("Camafy: Multimine's record of the blocks being dug could not be read ({}); digs of blocks that stay are no longer kept in step with it", e.toString());
    }
}
