package net.camacraft.camafy.client.season.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.patch.Patches;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.LongAdder;

/**
 * A block colour that looks at the blocks round it gets them from Distant Horizons' own LOD data (patch
 * {@code dh_tint_blocks}, mixins {@code client.distanthorizons.DhTintWithoutLevelBlocksMixin} and
 * {@code DhTintLevelBlocksMixin}, {@code -Dcamafy.dhTintBlocks=false}).
 *
 * <p>Distant Horizons 3.4 colours a tinted block of a LOD by calling the game's block colour with a stand-in level
 * that knows only the biome colours; any other question ({@code getBlockState}, {@code getFluidState},
 * {@code getBlockEntity}) throws. A block whose colour asks one of them is then coloured through a second stand-in,
 * which passes the question to the client's real level, from Distant Horizons' worker threads. Two things go wrong
 * there. The real level holds only the chunks round the player, so for far land the answer is air; and reading a chunk
 * the client thread is changing can throw ({@code MissingPaletteEntryException} out of {@code LevelChunk.getBlockState}),
 * after which Distant Horizons gives up on that block state for the rest of the session and draws it without its tint.
 * In the main pack the Aether's colour for short grass, ferns, tall grass and large ferns asks for the block under the
 * plant (plants on Aether grass take its colour), so every LOD plant took that path, and one lost race turned every
 * short grass of the session grey: on LODs past the first detail level a plant colours the ground under it, so whole
 * hillsides went grey-white between the brown sides of their grass blocks.
 *
 * <p>With the patch on, both stand-ins answer {@code getBlockState} and {@code getFluidState} from the LOD data the
 * colour is being worked out for (the block Distant Horizons itself holds at that place, at any distance, read as it
 * reads its biomes), and the first one answers {@code getBlockEntity} with none: such a block never needs the real
 * level, nothing is read from a client chunk off the client thread, and a plant on Aether grass far away takes the
 * Aether's colour as it does up close. Only this class names Distant Horizons' core classes, by name and through
 * method handles; if one of them is missing the patch stands down for the session (one line in the log) and Distant
 * Horizons goes on as shipped.
 *
 * @since 0.1.161
 */
public final class DhTintBlocks {
    private static final LongAdder ANSWERED = new LongAdder();
    private static volatile boolean failed;
    private static volatile Boolean on;

    private DhTintBlocks() {
    }

    /** Whether the patch runs (its switch and Camafy's patch list; read once). */
    public static boolean on() {
        Boolean o = on;
        if (o == null) {
            o = Patches.isOn("dh_tint_blocks") && !"false".equals(System.getProperty("camafy.dhTintBlocks"));
            on = o;
        }
        return o && !failed;
    }

    /** Questions answered from the LOD data since the client started (for the harness: proves the mixins applied). */
    public static long answered() {
        return ANSWERED.sum();
    }

    /**
     * The block Distant Horizons holds at {@code pos} in the LOD data {@code tintGetter} is colouring (air where it
     * holds none), or null to let Distant Horizons answer itself (the patch off or stood down).
     */
    @Nullable
    public static BlockState stateAt(Object tintGetter, BlockPos pos) {
        if (!on()) return null;
        try {
            BlockState state = Handles.stateAt(tintGetter, pos.getX(), pos.getY(), pos.getZ());
            ANSWERED.increment();
            return state;
        } catch (Throwable t) {
            standDown(t);
            return null;
        }
    }

    private static void standDown(Throwable t) {
        if (failed) return;
        failed = true;
        Camafy.LOGGER.warn("[camafy] Distant Horizons' LOD data could not be read for block colours ({}): its colours are worked out as it ships them", t.toString());
    }

    /** Distant Horizons' members, found once by name: its classes are not on Camafy's compile path. */
    private static final class Handles {
        private static final MethodHandle FULL_DATA_SOURCE, CLIENT_LEVEL_WRAPPER, GET_POS, GET_DETAIL_LEVEL, MIN_X, MIN_Z, GET_DATA_POINT,
                MAPPING, GET_WRAPPER, GET_ID, MIN_HEIGHT, BLOCK_STATE;
        private static final Class<?> FORGE_WRAPPER;

        static {
            try {
                ClassLoader loader = DhTintBlocks.class.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Class<?> getter = Class.forName("com.seibel.distanthorizons.common.wrappers.block.AbstractDhTintGetter_forge", false, loader);
                Class<?> source = Class.forName("com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2", false, loader);
                Class<?> level = Class.forName("com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper", false, loader);
                Class<?> sectionPos = Class.forName("com.seibel.distanthorizons.core.pos.DhSectionPos", false, loader);
                Class<?> map = Class.forName("com.seibel.distanthorizons.core.dataObjects.fullData.FullDataPointIdMap", false, loader);
                Class<?> pointUtil = Class.forName("com.seibel.distanthorizons.core.util.FullDataPointUtil", false, loader);
                Class<?> wrapper = Class.forName("com.seibel.distanthorizons.core.wrapperInterfaces.block.IBlockStateWrapper", false, loader);
                FORGE_WRAPPER = Class.forName("com.seibel.distanthorizons.common.wrappers.block.BlockStateWrapper_forge", false, loader);
                MethodHandles.Lookup inGetter = MethodHandles.privateLookupIn(getter, lookup);
                FULL_DATA_SOURCE = inGetter.findGetter(getter, "fullDataSource", source).asType(MethodType.methodType(Object.class, Object.class));
                CLIENT_LEVEL_WRAPPER = inGetter.findGetter(getter, "clientLevelWrapper", level).asType(MethodType.methodType(Object.class, Object.class));
                GET_POS = lookup.findVirtual(source, "getPos", MethodType.methodType(long.class)).asType(MethodType.methodType(long.class, Object.class));
                GET_DATA_POINT = lookup.findVirtual(source, "getDataPointAtRelPos", MethodType.methodType(long.class, int.class, int.class, int.class))
                        .asType(MethodType.methodType(long.class, Object.class, int.class, int.class, int.class));
                MAPPING = lookup.findGetter(source, "mapping", map).asType(MethodType.methodType(Object.class, Object.class));
                GET_WRAPPER = lookup.findVirtual(map, "getBlockStateWrapper", MethodType.methodType(wrapper, int.class))
                        .asType(MethodType.methodType(Object.class, Object.class, int.class));
                GET_DETAIL_LEVEL = lookup.findStatic(sectionPos, "getDetailLevel", MethodType.methodType(byte.class, long.class))
                        .asType(MethodType.methodType(int.class, long.class));
                MIN_X = lookup.findStatic(sectionPos, "getMinCornerBlockX", MethodType.methodType(int.class, long.class));
                MIN_Z = lookup.findStatic(sectionPos, "getMinCornerBlockZ", MethodType.methodType(int.class, long.class));
                GET_ID = lookup.findStatic(pointUtil, "getId", MethodType.methodType(int.class, long.class));
                MIN_HEIGHT = lookup.findVirtual(level, "getMinHeight", MethodType.methodType(int.class)).asType(MethodType.methodType(int.class, Object.class));
                BLOCK_STATE = lookup.findGetter(FORGE_WRAPPER, "blockState", BlockState.class).asType(MethodType.methodType(BlockState.class, Object.class));
            } catch (ReflectiveOperationException e) {
                throw new ExceptionInInitializerError(e);
            }
        }

        /** As {@code AbstractDhTintGetter.tryGetBlockTint} finds a column of its data source: by the section's corner and detail level. */
        static BlockState stateAt(Object tintGetter, int x, int y, int z) throws Throwable {
            Object source = (Object) FULL_DATA_SOURCE.invokeExact(tintGetter);
            Object level = (Object) CLIENT_LEVEL_WRAPPER.invokeExact(tintGetter);
            if (source == null || level == null) return Blocks.AIR.defaultBlockState();
            long sectionPos = (long) GET_POS.invokeExact(source);
            int detail = Math.max(0, (int) GET_DETAIL_LEVEL.invokeExact(sectionPos) - 6);
            int relX = (x - (int) MIN_X.invokeExact(sectionPos)) >> detail;
            int relZ = (z - (int) MIN_Z.invokeExact(sectionPos)) >> detail;
            long point = (long) GET_DATA_POINT.invokeExact(source, relX, relZ, y - (int) MIN_HEIGHT.invokeExact(level));
            if (point == 0L) return Blocks.AIR.defaultBlockState();
            Object map = (Object) MAPPING.invokeExact(source);
            Object wrapper;
            try {
                wrapper = (Object) GET_WRAPPER.invokeExact(map, (int) GET_ID.invokeExact(point));
            } catch (IndexOutOfBoundsException e) {
                return Blocks.AIR.defaultBlockState(); // an id the section's map does not hold (Distant Horizons skips such points too)
            }
            if (!FORGE_WRAPPER.isInstance(wrapper)) return Blocks.AIR.defaultBlockState();
            BlockState state = (BlockState) BLOCK_STATE.invokeExact(wrapper);
            return state == null ? Blocks.AIR.defaultBlockState() : state;
        }
    }
}
