package net.camacraft.camafy.client.vs.instancing;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraftforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * A ship's blocks in canonical form: the block states (registry ids) of the box its visible blocks fill, at positions
 * relative to that box's lowest corner. Two ships whose forms are equal are made of exactly the same blocks in the same
 * places, wherever they sit in the shipyard and however they are turned in the world, and can be drawn from one model.
 *
 * <p>Blocks nothing is drawn for ({@link #invisible}: light blocks, barriers, structure voids) count as air: they change
 * nothing a model shows, and Lively Lighting keeps placing and moving light blocks inside ships that are near a light in
 * the world, which would otherwise make every such ship one of a kind.
 */
final class ShipContent {

    /** Ships with a bigger box than this many cells are left to Valkyrien Skies (reading and comparing them costs too much). */
    static final int MAX_CELLS = 1 << 19;

    final int sizeX, sizeY, sizeZ;
    /** {@code Block.getId(state)} at {@code (y * sizeZ + z) * sizeX + x}; 0 is air. */
    final int[] states;
    final long hash;
    /** How many cells hold something that isn't air. */
    final int blocks;
    /** Where the box starts in the shipyard (not part of the form: two equal forms sit at different places). */
    final int minX, minY, minZ;

    private ShipContent(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ, int[] states, int blocks) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.states = states;
        this.blocks = blocks;
        long h = 1125899906842597L;
        h = 31 * h + sizeX;
        h = 31 * h + sizeY;
        h = 31 * h + sizeZ;
        for (int id : states) h = 31 * h + id;
        this.hash = h;
    }

    /** Why a ship can't be read: {@link #RETRY} (not all here yet) or {@link #UNSUITABLE} (never, as it is). */
    enum Failure {
        RETRY, UNSUITABLE
    }

    /** A read's outcome: the content, or why not. */
    record Read(@Nullable ShipContent content, @Nullable Failure failure) {
    }

    /** Whether nothing at all is drawn for this block: no model, no liquid, no block entity renderer's block. */
    static boolean invisible(BlockState state) {
        return state.getRenderShape() == RenderShape.INVISIBLE && state.getFluidState().isEmpty();
    }

    /**
     * Reads the blocks in {@code box} (a ship's blocks in the shipyard, inclusive; Valkyrien Skies' box, which invisible
     * blocks widen: the form is cut down to the visible ones). {@link Failure#RETRY} while a chunk of it isn't loaded on
     * this client; {@link Failure#UNSUITABLE} for a box too big, one with nothing visible in it, or one holding a block
     * entity that gives its block's model data of its own (the model then isn't a function of the block state).
     */
    static Read read(ClientLevel level, BoundingBox box) {
        int sx = box.getXSpan(), sy = box.getYSpan(), sz = box.getZSpan();
        if (sx <= 0 || sy <= 0 || sz <= 0) return new Read(null, Failure.UNSUITABLE);
        if ((long) sx * sy * sz > MAX_CELLS) return new Read(null, Failure.UNSUITABLE);
        int[] states = new int[sx * sy * sz];
        int blocks = 0;
        int minX = box.minX(), minY = box.minY(), minZ = box.minZ();
        int loX = Integer.MAX_VALUE, loY = Integer.MAX_VALUE, loZ = Integer.MAX_VALUE;
        int hiX = Integer.MIN_VALUE, hiY = Integer.MIN_VALUE, hiZ = Integer.MIN_VALUE;
        int minSection = level.getMinSection();
        for (int cx = minX >> 4; cx <= box.maxX() >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= box.maxZ() >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
                if (chunk == null || chunk.isEmpty()) return new Read(null, Failure.RETRY);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (box.isInside(be.getBlockPos()) && be.getModelData() != ModelData.EMPTY) return new Read(null, Failure.UNSUITABLE);
                }
                int x0 = Math.max(minX, cx << 4), x1 = Math.min(box.maxX(), (cx << 4) + 15);
                int z0 = Math.max(minZ, cz << 4), z1 = Math.min(box.maxZ(), (cz << 4) + 15);
                LevelChunkSection[] sections = chunk.getSections();
                for (int y = minY; y <= box.maxY(); y++) {
                    int index = (y >> 4) - minSection;
                    if (index < 0 || index >= sections.length) continue;
                    LevelChunkSection section = sections[index];
                    if (section == null || section.hasOnlyAir()) continue;
                    for (int z = z0; z <= z1; z++) {
                        int row = ((y - minY) * sz + (z - minZ)) * sx - minX;
                        for (int x = x0; x <= x1; x++) {
                            BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                            if (state.isAir() || invisible(state)) continue;
                            states[row + x] = Block.getId(state);
                            blocks++;
                            if (x < loX) loX = x;
                            if (x > hiX) hiX = x;
                            if (y < loY) loY = y;
                            if (y > hiY) hiY = y;
                            if (z < loZ) loZ = z;
                            if (z > hiZ) hiZ = z;
                        }
                    }
                }
            }
        }
        if (blocks == 0) return new Read(null, Failure.UNSUITABLE);
        if (loX == minX && loY == minY && loZ == minZ && hiX == box.maxX() && hiY == box.maxY() && hiZ == box.maxZ()) {
            return new Read(new ShipContent(minX, minY, minZ, sx, sy, sz, states, blocks), null);
        }
        // invisible blocks (a light block outside the hull) made the box bigger than what is seen: cut it down
        int tx = hiX - loX + 1, ty = hiY - loY + 1, tz = hiZ - loZ + 1;
        int[] tight = new int[tx * ty * tz];
        for (int y = 0; y < ty; y++) {
            for (int z = 0; z < tz; z++) {
                System.arraycopy(states, ((y + loY - minY) * sz + (z + loZ - minZ)) * sx + (loX - minX), tight, (y * tz + z) * tx, tx);
            }
        }
        return new Read(new ShipContent(loX, loY, loZ, tx, ty, tz, tight, blocks), null);
    }

    boolean sameAs(ShipContent other) {
        return hash == other.hash && sizeX == other.sizeX && sizeY == other.sizeY && sizeZ == other.sizeZ
                && Arrays.equals(states, other.states);
    }

    boolean inside(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < sizeX && y < sizeY && z < sizeZ;
    }

    /** The block state at a position relative to the box's lowest corner; air outside it. */
    BlockState state(int x, int y, int z) {
        if (!inside(x, y, z)) return Blocks.AIR.defaultBlockState();
        int id = states[(y * sizeZ + z) * sizeX + x];
        return id == 0 ? Blocks.AIR.defaultBlockState() : Block.stateById(id);
    }

    BlockState state(BlockPos local) {
        return state(local.getX(), local.getY(), local.getZ());
    }

    /** Whether the cell holds something a block model or a liquid is drawn for (what goes into the family's model). */
    static boolean drawnByModel(BlockState state) {
        return state.getRenderShape() == RenderShape.MODEL || !state.getFluidState().isEmpty();
    }
}
