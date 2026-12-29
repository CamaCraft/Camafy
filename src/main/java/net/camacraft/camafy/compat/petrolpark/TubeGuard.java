package net.camacraft.camafy.compat.petrolpark;

import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;

/**
 * Keeps the pneumatic tubes of Petrol's Parts to what a tube can be (0.1.170, patch {@code pneumatic_tube_guard}). They are
 * Petrolpark's Library's: {@code TubeSpline}, a {@code ClampedCubicSpline}, and {@code BuildTubePacket}.
 *
 * <p>The curve between a tube's two ends is worked out before anything asks how long it is, with a point every 0.19 blocks.
 * One end on a ship and one on the ground lie 28 million blocks apart, since a ship's blocks are in the shipyard: 149 million
 * points, more than the game has memory for. The server works the same curve out while it reads the message that lays a tube,
 * so a changed client could stop it with one message. A curve gets {@link #MOST_PLACES} points at most now; the longest tube
 * of 32 blocks needs 171. The mod itself then says that the tube is too long.
 *
 * <p>In the message, a list can't have more entries than there are bytes left, where the mod made room for any number. And
 * the ends have to be in loaded land near the player, a ship's where the ship is, before the server looks at them. Hooks in
 * {@code mixin.petrolpark}; {@code -Dcamafy.pneumaticTubeGuard=false} keeps them out.
 */
public final class TubeGuard {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int MOST_PLACES = 1024;
    private static final double LONGEST = 64.0;
    private static final double NEAR = 64.0;
    private static final long LOG_AGAIN_NANOS = 60_000_000_000L;
    private static final Object UNREAD = new Object();
    /** While this thread reads the message that lays a tube: {@link #UNREAD}, then the points of its curve. */
    private static final ThreadLocal<Object> READING = new ThreadLocal<>();
    private static long logged = System.nanoTime() - LOG_AGAIN_NANOS;

    private TubeGuard() {
    }

    /** How many points a curve gets where the mod wants this many. */
    public static int places(int wanted) {
        return Math.min(wanted, MOST_PLACES);
    }

    /** The size of a list as the message gives it. */
    public static int listSize(int size, ByteBuf message) {
        if (size < 0 || size > message.readableBytes()) throw new DecoderException("A list of " + size + " in the last " + message.readableBytes() + " bytes of a message");
        return size;
    }

    /** This thread is about to read a tube's points. */
    public static void reading() {
        READING.set(UNREAD);
    }

    /** A curve through these points is about to be worked out. */
    public static void curve(List<Vec3> points) {
        if (READING.get() == UNREAD) READING.set(points);
    }

    /** The points of the tube this thread has just read, its ends first and last, or null where they aren't known. */
    @SuppressWarnings("unchecked")
    @Nullable
    public static List<Vec3> read() {
        Object points = READING.get();
        READING.remove();
        return points instanceof List<?> list ? (List<Vec3>) list : null;
    }

    /** Whether the server may look at this tube: not too long, and both ends in loaded land near the player. On the server's thread. */
    public static boolean near(@Nullable ServerPlayer player, @Nullable List<Vec3> points) {
        if (player == null) return false;
        if (points == null) return true;
        double length = 0.0;
        for (int i = 1; i < points.size(); i++) length += points.get(i).distanceTo(points.get(i - 1));
        if (length <= LONGEST && near(player, points.get(0)) && near(player, points.get(points.size() - 1))) return true;
        long now = System.nanoTime();
        if (now - logged >= LOG_AGAIN_NANOS) {
            logged = now;
            LOG.warn("Camafy: {} asked for a pneumatic tube that is too long or far from them, and it wasn't laid (more are refused quietly for a minute)", player.getGameProfile().getName());
        }
        return false;
    }

    private static boolean near(ServerPlayer player, Vec3 end) {
        ServerLevel level = player.serverLevel();
        boolean loaded = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(Mth.floor(end.x)), SectionPos.blockToSectionCoord(Mth.floor(end.z))) != null;
        return loaded && Ships.toWorld(level, end).distanceToSqr(Ships.toWorld(level, player.position())) <= NEAR * NEAR;
    }
}
