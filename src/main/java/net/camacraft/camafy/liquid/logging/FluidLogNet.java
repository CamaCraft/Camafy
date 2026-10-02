package net.camacraft.camafy.liquid.logging;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.network.CamafyChannel;
import net.camacraft.camafy.network.Packets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Fluid-logging's channel, {@code camafy:fluidlog} (optional on both sides, clientbound only): a
 * chunk's records when a player starts watching it, and each record that changes. Records that go
 * because their block changed aren't sent: the client drops them itself when the block update arrives.
 *
 * @since 0.1.22
 */
public final class FluidLogNet {
    public static final CamafyChannel NET = CamafyChannel.createOptional(Camafy.id("fluidlog"), "1");

    /** What a client does with the records it is sent; set by Camafy's client half (client.liquid.FluidLogClient). */
    public interface ClientSink {
        void chunk(int chunkX, int chunkZ, long[] positions, String[] fluids);

        void change(long position, String fluid);
    }

    @Nullable
    private static volatile ClientSink clientSink;

    private FluidLogNet() {}

    /** Called once by the client half. */
    public static void setClientSink(ClientSink sink) {
        clientSink = sink;
    }

    static void register() {
        NET.clientbound(ChunkLogs.class, ChunkLogs::encode, ChunkLogs::decode, ChunkLogs::handle);
        NET.clientbound(LogChange.class, LogChange::encode, LogChange::decode, LogChange::handle);
    }

    static void sendChunk(ServerPlayer player, LevelChunk chunk, Long2ObjectMap<Fluid> logs) {
        if (!NET.hasChannel(player)) return;
        long[] keys = new long[logs.size()];
        String[] ids = new String[logs.size()];
        int i = 0;
        for (Long2ObjectMap.Entry<Fluid> e : logs.long2ObjectEntrySet()) {
            keys[i] = e.getLongKey();
            ids[i] = BuiltInRegistries.FLUID.getKey(e.getValue()).toString();
            i++;
        }
        NET.toPlayer(player, new ChunkLogs(chunk.getPos().x, chunk.getPos().z, keys, ids));
    }

    static void sendChange(LevelChunk chunk, BlockPos pos, @Nullable Fluid fluid) {
        NET.toTrackingChunk(chunk, new LogChange(pos.asLong(), fluid == null ? "" : BuiltInRegistries.FLUID.getKey(fluid).toString()));
    }

    /** All of one chunk's records (replacing whatever the client had for it). */
    public record ChunkLogs(int chunkX, int chunkZ, long[] positions, String[] fluids) {
        static void encode(ChunkLogs msg, FriendlyByteBuf buf) {
            buf.writeInt(msg.chunkX);
            buf.writeInt(msg.chunkZ);
            buf.writeVarInt(msg.positions.length);
            for (int i = 0; i < msg.positions.length; i++) {
                buf.writeLong(msg.positions[i]);
                buf.writeUtf(msg.fluids[i], 256);
            }
        }

        static ChunkLogs decode(FriendlyByteBuf buf) {
            int x = buf.readInt();
            int z = buf.readInt();
            int n = Math.min(buf.readVarInt(), 65536);
            long[] positions = new long[n];
            String[] fluids = new String[n];
            for (int i = 0; i < n; i++) {
                positions[i] = buf.readLong();
                fluids[i] = buf.readUtf(256);
            }
            return new ChunkLogs(x, z, positions, fluids);
        }

        static void handle(ChunkLogs msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSink sink = clientSink;
                if (sink != null) sink.chunk(msg.chunkX, msg.chunkZ, msg.positions, msg.fluids);
            });
        }
    }

    /** One record set (a fluid id) or removed (an empty id). */
    public record LogChange(long position, String fluid) {
        static void encode(LogChange msg, FriendlyByteBuf buf) {
            buf.writeLong(msg.position);
            buf.writeUtf(msg.fluid, 256);
        }

        static LogChange decode(FriendlyByteBuf buf) {
            return new LogChange(buf.readLong(), buf.readUtf(256));
        }

        static void handle(LogChange msg, Supplier<NetworkEvent.Context> ctx) {
            Packets.handleEither(ctx, () -> {
                ClientSink sink = clientSink;
                if (sink != null) sink.change(msg.position, msg.fluid);
            });
        }
    }
}
