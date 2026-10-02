package net.camacraft.camafy.client.liquid;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.camacraft.camafy.liquid.logging.FluidLogNet;
import net.camacraft.camafy.liquid.logging.FluidLogging;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * The client half of fluid-logging: applies the records the server sends to the client's chunks and
 * redraws the blocks they name (their liquid's textures, tint and surface).
 *
 * @since 0.1.22
 */
public final class FluidLogClient implements FluidLogNet.ClientSink {
    private FluidLogClient() {}

    /** Called once from Camafy's client init. */
    public static void init() {
        FluidLogNet.setClientSink(new FluidLogClient());
    }

    @Override
    public void chunk(int chunkX, int chunkZ, long[] positions, String[] fluids) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) return;
        Long2ObjectOpenHashMap<Fluid> logs = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < positions.length; i++) {
            Fluid fluid = fluid(fluids[i]);
            if (fluid != null) logs.put(positions[i], fluid);
        }
        FluidLogging.putRecords(chunk, logs);
        for (long position : positions) redraw(position);
    }

    @Override
    public void change(long position, String fluid) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        BlockPos pos = BlockPos.of(position);
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return;
        FluidLogging.putRecord(chunk, position, fluid(fluid));
        redraw(position);
    }

    @Nullable
    private static Fluid fluid(String id) {
        if (id == null || id.isEmpty()) return null;
        ResourceLocation key = ResourceLocation.tryParse(id);
        Fluid fluid = key == null ? null : BuiltInRegistries.FLUID.getOptional(key).orElse(null);
        return fluid == null || fluid == Fluids.EMPTY ? null : fluid;
    }

    private static void redraw(long position) {
        BlockPos p = BlockPos.of(position);
        Minecraft.getInstance().levelRenderer.setBlocksDirty(p.getX() - 1, p.getY() - 1, p.getZ() - 1, p.getX() + 1, p.getY() + 1, p.getZ() + 1);
    }
}
