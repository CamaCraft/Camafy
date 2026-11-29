package net.camacraft.camafy.client.season.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.data.IDhApiTerrainDataRepo;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The Distant Horizons half of {@link DhLodChunkUpdates}: the only class there that names a DH type, loaded only when DH
 * is present. The level wrapper is the API's own for the client's level: on a server the client level's, in single
 * player the server level of the same dimension (the API lists the server-side wrappers there; DH's single player world
 * takes the client's chunk for its server level).
 */
final class DhLodChunkUpdatesImpl {
    private DhLodChunkUpdatesImpl() {
    }

    /** Loads the API classes, so a DH without them fails at setup rather than on the first change. */
    static void touch() {
        Object ignored = DhApi.Delayed.terrainRepo;
    }

    // DH core, by name (not API): its near clip of the moment and two culling settings, read once a second
    private static final String RENDER_UTIL = "com.seibel.distanthorizons.core.util.RenderUtil";
    private static final String CULLING = "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Culling";
    private static java.lang.reflect.Method nearClip;
    private static Object blocksToIgnore, enableCaveCulling, caveCullingHeight;
    private static boolean looked;

    private static void look() {
        if (looked) return;
        looked = true;
        ClassLoader cl = DhLodChunkUpdatesImpl.class.getClassLoader();
        try {
            nearClip = Class.forName(RENDER_UTIL, true, cl).getMethod("getNearClipPlaneInBlocks");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
        try {
            Class<?> c = Class.forName(CULLING, true, cl);
            blocksToIgnore = c.getField("blocksToIgnore").get(null);
            enableCaveCulling = c.getField("enableCaveCulling").get(null);
            caveCullingHeight = c.getField("caveCullingHeight").get(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
        }
    }

    private static Object value(Object entry) throws ReflectiveOperationException {
        return entry == null ? null : entry.getClass().getMethod("get").invoke(entry);
    }

    /** DH's near clip of the moment in blocks (it shrinks while the camera moves fast), NaN when it can't be read. */
    static float nearClipBlocks() {
        look();
        if (nearClip == null) return Float.NaN;
        try {
            return ((Number) nearClip.invoke(null)).floatValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Float.NaN;
        }
    }

    /** Whether DH leaves out blocks without collision ({@code blocksToIgnore NON_COLLIDING}); false when unknown. */
    static boolean ignoresNonColliding() {
        look();
        try {
            Object v = value(blocksToIgnore);
            return v != null && "NON_COLLIDING".equals(String.valueOf(v));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * The height under which DH culls caves (a data point with no sky light whose top lies under its
     * {@code caveCullingHeight}, in a world without a ceiling, not the End): a block whose top is under this is not drawn
     * there. {@code Integer.MIN_VALUE} when cave culling is off or unknown.
     */
    static int caveCullingBelow() {
        look();
        try {
            Object on = value(enableCaveCulling), h = value(caveCullingHeight);
            if (!Boolean.TRUE.equals(on) || !(h instanceof Number n)) return Integer.MIN_VALUE;
            return n.intValue() - 1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Integer.MIN_VALUE;
        }
    }

    /** Hands the chunk to DH; null when it was taken, else why not. */
    static String submit(ClientLevel level, LevelChunk chunk) {
        IDhApiWorldProxy world = DhApi.Delayed.worldProxy;
        IDhApiTerrainDataRepo repo = DhApi.Delayed.terrainRepo;
        if (world == null || repo == null) return "DH not ready";
        if (!world.worldLoaded()) return "no DH world";
        IDhApiLevelWrapper wrapper = null, sameDimension = null;
        for (IDhApiLevelWrapper w : world.getAllLoadedLevelWrappers()) {
            Object mc = w.getWrappedMcObject();
            if (mc == level) {
                wrapper = w;
                break;
            }
            if (sameDimension == null && mc instanceof Level l && !(mc instanceof ClientLevel) && l.dimension().equals(level.dimension())) sameDimension = w;
        }
        if (wrapper == null) wrapper = sameDimension;
        if (wrapper == null) return "no DH level for " + level.dimension().location();
        DhApiResult<Void> result = repo.overwriteChunkDataAsync(wrapper, new Object[]{chunk, level});
        return result.success ? null : result.message;
    }
}
