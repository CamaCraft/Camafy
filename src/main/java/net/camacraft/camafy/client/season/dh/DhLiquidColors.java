package net.camacraft.camafy.client.season.dh;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;

import java.util.concurrent.atomic.LongAdder;

/**
 * Distant Horizons' LODs show other mods' liquids in their own colour (patch {@code dh_liquid_colors}). DH colours a
 * liquid's LOD point from the liquid block's particle texture and then tints it through the game's {@code BlockColors},
 * which has an entry for water alone. A modded liquid takes its colour from its fluid type instead
 * ({@code IClientFluidTypeExtensions.getTintColor}: the liquids of Flow Fun! and most other mods are a greyscale texture
 * tinted there), so on the LODs it was the texture's grey: a white sea of oil beyond the render distance. With this on,
 * every liquid block other than water and lava whose fluid has a tint is put on DH's colour override (DH's API,
 * {@code DhApiBlockStateWrapperCreatedEvent} and {@code DhApiBlockColorOverrideEvent}), and a LOD point DH left untinted
 * takes the fluid's tint times DH's own base colour, as the game draws it up close. Water and lava, and a liquid a mod
 * tints through {@code BlockColors}, keep DH's colour. No DH type is named here: {@link DhLiquidColorsImpl} has them and
 * is only loaded when DH is present.
 *
 * @since 0.1.111
 */
public final class DhLiquidColors {
    static final LongAdder RECOLOURED = new LongAdder();
    static final LongAdder LIQUIDS = new LongAdder();
    private static volatile boolean ready;

    private DhLiquidColors() {
    }

    /** Client setup, before Distant Horizons makes its block wrappers (they are made once a session). */
    public static void init() {
        if (!ModPresence.isLoaded("distanthorizons")) return;
        if (!net.camacraft.camafy.patch.Patches.isOn("dh_liquid_colors")) return;
        try {
            DhLiquidColorsImpl.bind();
            ready = true;
            Camafy.LOGGER.info("[camafy] Distant Horizons' LODs show other mods' liquids in their own colour");
        } catch (Throwable t) {
            Camafy.LOGGER.warn("[camafy] Distant Horizons' LODs keep modded liquids uncoloured (its API isn't usable): {}", t.toString());
        }
    }

    /** Whether the module runs (for the harness). */
    public static boolean ready() {
        return ready;
    }

    /** Liquid blocks put on DH's colour override this session (for the harness). */
    public static long liquids() {
        return LIQUIDS.sum();
    }

    /** LOD points given a liquid's tint since the client started (for the harness). */
    public static long recoloured() {
        return RECOLOURED.sum();
    }

    /** The tint a liquid block's LODs take, or -1 for one DH colours itself (for the harness). */
    public static int tintOf(Object blockState) {
        return ready ? DhLiquidColorsImpl.tintOf(blockState) : -1;
    }
}
