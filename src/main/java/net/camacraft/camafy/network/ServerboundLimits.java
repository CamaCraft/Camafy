package net.camacraft.camafy.network;

import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.config.ConfigUtil;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What a client may send a server, held to the game's own sizes ({@code [network]} in camafy-common.toml; 0.1.89).
 * <p>
 * The game refuses a packet from a client that is longer than about two megabytes, or that claims to unpack to more
 * than eight. A big pack needs far larger packets <em>toward</em> the client (its recipes, tags and registries), and
 * the mods that lift the limits for that (Packet Fixer, in this pack with every size unlimited) lift them in both
 * directions: with them a client may send the server a single packet that claims to unpack to hundreds of megabytes,
 * and the server inflates it. Nothing a client legitimately sends comes near the game's own limits, so this puts
 * them back for that one direction, and counts the bytes a connection sends in a second.
 * <p>
 * A handler behind the frame splitter of every connection a server accepts, before decompression and decoding:
 * <ul>
 * <li>a frame longer than {@code maxServerboundPacketBytes} (2 MiB, the game's own),</li>
 * <li>a compressed frame that claims to unpack to more than {@code maxServerboundUncompressedBytes} (8 MiB, the
 * game's own), read from its first bytes before anything is inflated,</li>
 * <li>more than {@code maxServerboundBytesPerSecond} from one connection in a second (16 MiB),</li>
 * </ul>
 * closes the connection, with one line in the log (at most one every ten seconds). It also covers connections that
 * have not logged in yet. Each value 0 switches that limit off; {@code serverboundLimits = false} all of them.
 * The packets a server sends are not touched.
 */
public final class ServerboundLimits {
    public static final String HANDLER = "camafy_serverbound_limits";

    private static ForgeConfigSpec.BooleanValue ENABLED, RATE_BY_CLOCK;
    private static ForgeConfigSpec.IntValue MAX_FRAME, MAX_UNCOMPRESSED, MAX_PER_SECOND, JOIN_GRACE;

    private static final AtomicBoolean ANNOUNCED = new AtomicBoolean();
    private static final AtomicLong LAST_LOG = new AtomicLong();
    private static final AtomicLong REFUSED = new AtomicLong();

    private ServerboundLimits() {}

    /** Defines {@code [network]} on Camafy's common spec. Called once while {@code CamafyConfig} builds it. */
    public static void define(ForgeConfigSpec.Builder b) {
        b.comment("What a client may send this server (network.ServerboundLimits). The game refuses a packet from a client over",
                "about 2 MB, or one that claims to unpack to more than 8 MB; mods that lift packet limits for the big packets a",
                "pack sends its clients lift them for what clients send too. These put the game's own sizes back for that one",
                "direction. Nothing a client legitimately sends comes near them. The packets the server sends are not touched.").push("network");
        ENABLED = b.comment("Off: no limit on what clients send beyond what the game and the pack's other mods leave.")
                .define("serverboundLimits", true);
        MAX_FRAME = b.comment("The longest packet a client may send, in bytes as it arrives (compressed). 0: no limit.")
                .defineInRange("maxServerboundPacketBytes", 2_097_152, 0, Integer.MAX_VALUE);
        MAX_UNCOMPRESSED = b.comment("The most a packet from a client may claim to unpack to, in bytes. 0: no limit.")
                .defineInRange("maxServerboundUncompressedBytes", 8_388_608, 0, Integer.MAX_VALUE);
        MAX_PER_SECOND = b.comment("The most one connection may send in a second, in bytes as they arrive. 0: no limit.")
                .defineInRange("maxServerboundBytesPerSecond", 16_777_216, 0, Integer.MAX_VALUE);
        RATE_BY_CLOCK = b.comment("server.properties' rate-limit counts a connection's packets per 20 server ticks, not per second: after the",
                        "server has frozen for some seconds every honest client looks like a flood and is kicked. On: the count is",
                        "brought back to a second by the clock before the game compares it. Off: the game's own counting.")
                .define("rateLimitByTheClock", true);
        JOIN_GRACE = b.comment("A client that has just joined is busy on its main thread (JEI and the pack's other mods load there, 12 to 50 s",
                        "measured in the main pack) and answers nothing meanwhile; the game drops a connection that is silent for 30 s.",
                        "For this many seconds after a join the server waits instead: an unanswered keep-alive does not kick, and the",
                        "connection's read timeout is this long. After it the game's own 30 s hold again. 0: the game's own from the start.")
                .defineInRange("joinTimeoutGraceSeconds", 120, 0, 600);
        b.pop();
    }

    /** For how long after a join a silent client is waited for ({@code mixin.network.ServerJoinTimeoutGraceMixin}); 0 for never. */
    public static int joinGraceSeconds() {
        return value(JOIN_GRACE, 120);
    }

    /** Whether a connection's packets-per-second figures are corrected by the clock ({@code mixin.network.ConnectionRateClockMixin}). */
    public static boolean rateByTheClock() {
        return RATE_BY_CLOCK == null || ConfigUtil.getOr(RATE_BY_CLOCK, true);
    }

    private static boolean enabled() {
        return ENABLED == null || ConfigUtil.getOr(ENABLED, true);
    }

    private static int value(ForgeConfigSpec.IntValue v, int fallback) {
        return v == null ? fallback : ConfigUtil.getOr(v, fallback);
    }

    /** Connections closed since the server started. */
    public static long refused() {
        return REFUSED.get();
    }

    /** Puts the handler behind the frame splitter of a connection the server has just accepted. */
    public static void install(Channel channel) {
        try {
            if (channel.pipeline().get("splitter") == null || channel.pipeline().get(HANDLER) != null) return;
            channel.pipeline().addAfter("splitter", HANDLER, new Handler());
            if (ANNOUNCED.compareAndSet(false, true)) {
                Camafy.LOGGER.info("[Camafy] serverbound packet limits: {} bytes a packet, {} unpacked, {} a second ([network] in camafy-common.toml)",
                        value(MAX_FRAME, 2_097_152), value(MAX_UNCOMPRESSED, 8_388_608), value(MAX_PER_SECOND, 16_777_216));
            }
        } catch (RuntimeException e) {
            // a pipeline another mod laid out differently: this connection goes without, the game's own checks remain
            if (ANNOUNCED.compareAndSet(false, true)) Camafy.LOGGER.warn("[Camafy] serverbound packet limits could not be installed: {}", e.toString());
        }
    }

    private static final class Handler extends ChannelInboundHandlerAdapter {
        private long windowStart;
        private long windowBytes;
        private boolean compressed;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (!(msg instanceof ByteBuf frame) || !enabled()) {
                ctx.fireChannelRead(msg);
                return;
            }
            int size = frame.readableBytes();
            int maxFrame = value(MAX_FRAME, 2_097_152);
            if (maxFrame > 0 && size > maxFrame) {
                refuse(ctx, msg, "a packet of " + size + " bytes");
                return;
            }
            int maxUncompressed = value(MAX_UNCOMPRESSED, 8_388_608);
            if (maxUncompressed > 0) {
                // once the connection compresses, every frame starts with the size it unpacks to (0: sent as it is)
                if (!compressed) compressed = ctx.pipeline().get("decompress") != null;
                if (compressed) {
                    long claimed = peekVarInt(frame);
                    if (claimed > maxUncompressed) {
                        refuse(ctx, msg, "a packet claiming to unpack to " + claimed + " bytes");
                        return;
                    }
                }
            }
            int maxPerSecond = value(MAX_PER_SECOND, 16_777_216);
            if (maxPerSecond > 0) {
                long now = System.nanoTime();
                if (now - windowStart > 1_000_000_000L) {
                    windowStart = now;
                    windowBytes = 0;
                }
                windowBytes += size;
                if (windowBytes > maxPerSecond) {
                    refuse(ctx, msg, windowBytes + " bytes in a second");
                    return;
                }
            }
            ctx.fireChannelRead(msg);
        }

        /** The VarInt at the frame's start, without consuming it; -1 when there is none to read. */
        private static long peekVarInt(ByteBuf frame) {
            long value = 0;
            int index = frame.readerIndex(), end = frame.writerIndex();
            for (int shift = 0; shift < 35 && index < end; shift += 7) {
                byte b = frame.getByte(index++);
                value |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return value;
            }
            return -1;
        }

        private static void refuse(ChannelHandlerContext ctx, Object msg, String what) {
            ReferenceCountUtil.release(msg);
            REFUSED.incrementAndGet();
            long now = System.currentTimeMillis(), last = LAST_LOG.get();
            if (now - last > 10_000L && LAST_LOG.compareAndSet(last, now)) {
                Camafy.LOGGER.warn("[Camafy] closed the connection from {}: {} ({} closed so far; [network] in camafy-common.toml)",
                        ctx.channel().remoteAddress(), what, REFUSED.get());
            }
            ctx.close();
        }
    }
}
