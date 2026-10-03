package net.camacraft.camafy.client.render;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.BitSet;

/**
 * A pack-wide fix to Flywheel 1.0 (Create 6's renderer, the version Camafy bundles), switch
 * {@code render.flywheelFastLightSections} in {@code camafy-client.toml}; gated to Flywheel 1.0.x by
 * {@code CamafyMixinPlugin}, applied by {@code mixin.client.flywheel.FlywheelLightDataCollectorMixin}.
 *
 * <p>Flywheel keeps the light of every section round a contraption (and anything else lit by its shaders) for its
 * GPU: an 18x18x18 box, the section and a one-block border, of light levels and of "solid" bits. Whenever light
 * changes in a section, every tracked section within one section of it is collected again, all in one task its
 * frame waits on. The light levels come straight from vanilla's light arrays, but the solid bits came from
 * {@code level.getBlockState} for each of the 5,832 blocks, one chunk lookup (through every mod's hooks on
 * {@code getChunk}) per block: most of a collection's time. A moving light by a contraption (a torch held with
 * Lively Lighting, which moves real light blocks) changes light every tick, and the owner's game lagged badly
 * by Create parts (2026-10-03). Here the box's blocks are read a section at a time: the nine chunk columns it
 * touches are looked up once, an all-air section is skipped whole, and each block comes straight from its
 * section's palette. The bits are the same as Flywheel's: {@code canOcclude() && isCollisionShapeFullBlock}, with
 * void air (not solid) outside the build height and in unloaded columns, as {@code Level.getBlockState} gives.
 * And a section collected only for its neighbour's light update gets just the cells of its box in the updated
 * neighbours read again ({@link #refreshBorderOnly}), not the whole box.
 *
 * <p>Remove: the mixin, this class and the switch, once Flywheel reads the box itself a section at a time.
 *
 * @since 0.1.25
 */
public final class FlywheelLightSections {
    private FlywheelLightSections() {}

    private static final int BOX = 18;
    private static final int BLOCKS = BOX * BOX * BOX;
    private static final int WORDS = (BLOCKS + 63) >>> 6;
    private static final ThreadLocal<long[]> BITS = ThreadLocal.withInitial(() -> new long[WORDS]);

    /**
     * Writes {@code section}'s solid bits at {@code ptr} as Flywheel's {@code LightDataCollector.collectSolidData}
     * does (bit {@code (x + 1) + (z + 1) * 18 + (y + 1) * 324}, as longs up to the last one set, the rest of the
     * section already zeroed), or returns false to leave it to Flywheel: switched off, or not the client's level
     * (Ponder's and other virtual levels keep Flywheel's own reading).
     */
    public static boolean collectSolid(LevelAccessor accessor, long ptr, long section) {
        if (!(accessor instanceof ClientLevel level) || level.isDebug() || !CamafyClientConfig.flywheelFastLightSections()) return false;
        long[] bits = BITS.get();
        Arrays.fill(bits, 0L);
        int sectionX = SectionPos.x(section);
        int sectionZ = SectionPos.z(section);
        int xMin = SectionPos.sectionToBlockCoord(sectionX);
        int yMin = SectionPos.sectionToBlockCoord(SectionPos.y(section));
        int zMin = SectionPos.sectionToBlockCoord(sectionZ);
        // the chunk columns the box touches, [z][x] from -1 to +1: null when not loaded (Level.getBlockState: void air)
        LevelChunk[] columns = new LevelChunk[9];
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                columns[(dz + 1) * 3 + dx + 1] = level.getChunkSource().getChunk(sectionX + dx, sectionZ + dz, false);
            }
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int last = -1;
        for (int y = -1; y < 17; y++) {
            int worldY = yMin + y;
            if (level.isOutsideBuildHeight(worldY)) continue;
            int sectionIndex = level.getSectionIndex(worldY);
            int rowBase = (y + 1) * BOX * BOX;
            for (int z = -1; z < 17; z++) {
                int worldZ = zMin + z;
                int columnRow = (z < 0 ? 0 : z > 15 ? 2 : 1) * 3;
                LevelChunkSection previous = null;
                boolean previousEmpty = true;
                for (int x = -1; x < 17; x++) {
                    LevelChunk chunk = columns[columnRow + (x < 0 ? 0 : x > 15 ? 2 : 1)];
                    if (chunk == null) continue;
                    LevelChunkSection[] sections = chunk.getSections();
                    if (sectionIndex < 0 || sectionIndex >= sections.length) continue;
                    LevelChunkSection blocks = sections[sectionIndex];
                    if (blocks != previous) {
                        previous = blocks;
                        previousEmpty = blocks.hasOnlyAir();
                    }
                    if (previousEmpty) continue;
                    int worldX = xMin + x;
                    BlockState state = blocks.getBlockState(worldX & 15, worldY & 15, worldZ & 15);
                    if (state.canOcclude() && state.isCollisionShapeFullBlock(level, pos.set(worldX, worldY, worldZ))) {
                        int index = rowBase + (z + 1) * BOX + x + 1;
                        bits[index >>> 6] |= 1L << index;
                        last = Math.max(last, index >>> 6);
                    }
                }
            }
        }
        // as BitSet.toLongArray: the words up to the last one with a bit set
        for (int word = 0; word <= last; word++) {
            MemoryUtil.memPutLong(ptr + word * 8L, bits[word]);
        }
        return true;
    }

    /** Where a section's light bytes start in Flywheel's section layout: after the solid bits, ceil(5832 / 32) ints. */
    private static final int SOLID_SIZE_BYTES = (BLOCKS + 31) / 32 * 4;
    private static volatile MethodHandle arenaField;
    private static volatile MethodHandle indexToPointer;
    private static volatile boolean arenaFailed;

    /**
     * Flywheel's {@code LightStorage.collectSection} for a section collected only because a section next to it had a
     * light update (Flywheel recollects every tracked section within one section of each update, whole): its own light
     * didn't change, so only the cells of its box that lie in the updated sections next to it can have (vanilla and
     * Starlight report a light change to every section whose 18x18x18 box holds the changed block, and even if an
     * engine reported only the changed section, every changed cell lies in a reported one). Those cells' light is
     * read again, a face of 256 cells at most per neighbour, in place of all 5,832 cells and their solid bits; the
     * section is marked changed for upload. Returns false to leave it to Flywheel: switched off, not the client's
     * level, a section not tracked yet (collected whole when it starts), a section whose own light changed, or none of
     * its neighbours updated.
     *
     * @param storage           Flywheel's LightStorage
     * @param section2ArenaIndex its section slots (-1: not tracked)
     * @param changed            its sections to upload
     * @param updatedSections    the sections with a light update this frame
     */
    public static boolean refreshBorderOnly(Object storage, LevelAccessor accessor, Long2IntMap section2ArenaIndex, BitSet changed,
                                            LongSet updatedSections, long section) {
        if (!(accessor instanceof ClientLevel level) || !CamafyClientConfig.flywheelFastLightSections() || arenaFailed) return false;
        if (updatedSections.contains(section)) return false;
        int index = section2ArenaIndex.get(section);
        if (index < 0 || !section2ArenaIndex.containsKey(section)) return false;
        boolean anyUpdated = false;
        for (int dy = -1; dy <= 1 && !anyUpdated; dy++) {
            for (int dz = -1; dz <= 1 && !anyUpdated; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if ((dx | dy | dz) != 0 && updatedSections.contains(SectionPos.offset(section, dx, dy, dz))) {
                        anyUpdated = true;
                        break;
                    }
                }
            }
        }
        if (!anyUpdated) return false;
        long ptr = arenaPointer(storage, index);
        if (ptr == 0L) return false;
        LayerLightEventListener blockLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        LayerLightEventListener skyLight = level.getLightEngine().getLayerListener(LightLayer.SKY);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int xMin = SectionPos.sectionToBlockCoord(SectionPos.x(section));
        int yMin = SectionPos.sectionToBlockCoord(SectionPos.y(section));
        int zMin = SectionPos.sectionToBlockCoord(SectionPos.z(section));
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    if ((dx | dy | dz) == 0 || !updatedSections.contains(SectionPos.offset(section, dx, dy, dz))) continue;
                    // this neighbour's cells in the box: its layer next to the section (-1 or 16) or the section's span
                    int y0 = dy < 0 ? -1 : dy > 0 ? 16 : 0, y1 = dy < 0 ? -1 : dy > 0 ? 16 : 15;
                    int z0 = dz < 0 ? -1 : dz > 0 ? 16 : 0, z1 = dz < 0 ? -1 : dz > 0 ? 16 : 15;
                    int x0 = dx < 0 ? -1 : dx > 0 ? 16 : 0, x1 = dx < 0 ? -1 : dx > 0 ? 16 : 15;
                    for (int y = y0; y <= y1; y++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int x = x0; x <= x1; x++) {
                                pos.set(xMin + x, yMin + y, zMin + z);
                                int packed = blockLight.getLightValue(pos) & 15 | (skyLight.getLightValue(pos) & 15) << 4;
                                MemoryUtil.memPutByte(ptr + SOLID_SIZE_BYTES + (x + 1) + (z + 1) * BOX + (y + 1) * BOX * BOX, (byte) packed);
                            }
                        }
                    }
                }
            }
        }
        changed.set(index);
        return true;
    }

    /** {@code storage.arena.indexToPointer(index)} (Flywheel's CpuArena, not on Camafy's classpath), or 0 if unreachable. */
    private static long arenaPointer(Object storage, int index) {
        try {
            if (arenaField == null) {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Field field = storage.getClass().getField("arena");
                arenaField = lookup.unreflectGetter(field);
                indexToPointer = lookup.unreflect(field.getType().getMethod("indexToPointer", int.class));
            }
            Object arena = arenaField.invoke(storage);
            return (long) indexToPointer.invoke(arena, index);
        } catch (Throwable t) {
            arenaFailed = true;
            LoggerFactory.getLogger("Camafy").warn("Camafy: can't reach Flywheel's light arena ({}); its sections are collected whole", t.toString());
            return 0L;
        }
    }
}
