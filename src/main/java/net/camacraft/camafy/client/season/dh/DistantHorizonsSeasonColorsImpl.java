package net.camacraft.camafy.client.season.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiWorldProxy;
import com.seibel.distanthorizons.api.objects.DhApiResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

import java.lang.reflect.Method;

/**
 * The Distant Horizons half of {@link DistantHorizonsSeasonColors}: the only class here that names a DH type, so it
 * is loaded only when DH is present. The colour caches are DH core, not API, and found by name: the client level's
 * wrapper ({@code ClientLevelWrapper_forge.getWrapper(ClientLevel)}, whose {@code clearBlockColorCache} drops its
 * per-block-state colour objects; the API's {@code getAllLoadedLevelWrappers} gives the server-side wrappers in
 * single player, which keep no colours) and the static tint cache ({@code ClientBlockStateColorCache_forge.clearCachedTints}).
 * Then the render proxy's render data cache is dropped through the API, which makes DH rebuild its LOD meshes from
 * the stored block and biome data with the colours of today.
 */
final class DistantHorizonsSeasonColorsImpl {
    private static final String CLIENT_LEVEL_WRAPPER = "com.seibel.distanthorizons.common.wrappers.world.ClientLevelWrapper_forge";
    private static final String BLOCK_STATE_COLOR_CACHE = "com.seibel.distanthorizons.common.wrappers.block.ClientBlockStateColorCache_forge";

    private DistantHorizonsSeasonColorsImpl() {
    }

    /** Loads the API classes, so a DH without them fails at setup rather than on the first season change. */
    static void touch() {
        Object ignored = DhApi.Delayed.renderProxy;
    }

    /** Clears the colour caches and the render data; a line saying what was done. */
    static String refresh() {
        IDhApiWorldProxy world = DhApi.Delayed.worldProxy;
        IDhApiRenderProxy render = DhApi.Delayed.renderProxy;
        if (world == null || render == null) return "DH not ready";
        StringBuilder done = new StringBuilder();
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            try {
                Class<?> wrappers = Class.forName(CLIENT_LEVEL_WRAPPER, true, DistantHorizonsSeasonColorsImpl.class.getClassLoader());
                Object wrapper = wrappers.getMethod("getWrapper", ClientLevel.class).invoke(null, level);
                if (clearColorCache(wrapper)) done.append("client level colours cleared, ");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                done.append("client level colours kept (").append(e.getClass().getSimpleName()).append("), ");
            }
        }
        try {
            Class<?> cache = Class.forName(BLOCK_STATE_COLOR_CACHE, true, DistantHorizonsSeasonColorsImpl.class.getClassLoader());
            cache.getMethod("clearCachedTints").invoke(null);
            done.append("tints cleared, ");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            done.append("tints kept (").append(e.getClass().getSimpleName()).append("), ");
        }
        int cleared = 0, levels = 0;
        if (world.worldLoaded()) {
            for (IDhApiLevelWrapper wrapper : world.getAllLoadedLevelWrappers()) {
                levels++;
                if (clearColorCache(wrapper)) cleared++;
            }
        }
        done.append("colour caches cleared on ").append(cleared).append(" of ").append(levels).append(" API levels, ");
        DhApiResult<Boolean> result = render.clearRenderDataCache();
        done.append(result.success ? "render data dropped" : "render data kept: " + result.message);
        return done.toString();
    }

    /** Calls the wrapper's {@code clearBlockColorCache} when it has one (a client level wrapper). */
    private static boolean clearColorCache(Object wrapper) {
        try {
            Method clear = wrapper.getClass().getMethod("clearBlockColorCache");
            clear.invoke(wrapper);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
