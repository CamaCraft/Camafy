package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;

/**
 * Coloured lightning (0.1.38): a weather renderer may give the lightning in its cells a colour
 * ({@link WeatherRenderer#boltColor}, More Weathers' coloured thunderstorms). Vanilla's bolts that strike inside such a
 * cell are drawn in it ({@code mixin.client.LightningBoltColourMixin}: the colour of each of the bolt's quads, which
 * vanilla draws additive at 0.45/0.45/0.5), and the sky flash a bolt sets off takes it ({@link #tintSky}, on top of
 * vanilla's white flash in {@code ClientLevel.getSkyColor}). Mods that draw their own bolts (More Weathers' distant
 * strikes) ask {@link #at} for the colour and call {@link #flashed} when they flash the sky. No renderer gives a colour
 * unless its mod asks, so nothing changes without one. Render thread.
 */
public final class BoltColours {
    /** A flash takes its bolt's colour for this many ticks after the bolt (vanilla's flash lasts two). */
    private static final int FLASH_TICKS = 8;
    /** How far the sky moves toward the colour at the flash's height (vanilla's white flash: 0.45). */
    private static final float SKY_SHARE = 0.55F;

    /** The bolt being drawn: its colour as components scaled to vanilla's bolt brightness, or null. */
    private static float[] drawing;
    private static int flashColor = -1;
    private static long flashAt = Long.MIN_VALUE;

    private BoltColours() {}

    /** The lightning colour where a bolt strikes at {@code (x, z)} ({@code 0xRRGGBB}), or -1 for vanilla's. */
    public static int at(ClientLevel level, double x, double z) {
        if (level != Minecraft.getInstance().level || !Minecraft.getInstance().isSameThread()) return -1;
        ClientWeatherState state = ClientWeatherHooks.state();
        if (state == null) return -1;
        for (ClientCell c : state.cells) {
            if (c.renderer == null || !c.containsColumn(x, z)) continue;
            try {
                int rgb = c.renderer.boltColor(c);
                if (rgb >= 0) return rgb & 0xFFFFFF;
            } catch (RuntimeException e) {
                LogOnce.error(Camafy.LOGGER, "bolt-colour:" + c.typeId, "Weather renderer for {} failed in boltColor; only this is logged once", c.typeId, e);
            }
        }
        return -1;
    }

    /** A mod's own bolt of this colour (-1: vanilla's) flashed the sky now. */
    public static void flashed(int rgb) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || rgb < 0) return;
        flashColor = rgb;
        flashAt = level.getGameTime();
    }

    /** A bolt arrived on this client: the flash it sets off takes its colour. */
    static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof LightningBolt bolt)) return;
        if (!(event.getLevel() instanceof ClientLevel level)) return;
        flashed(at(level, bolt.getX(), bolt.getZ()));
    }

    /** {@code LightningBoltRenderer.render}'s head: the colour for this bolt's quads. */
    public static void beginBolt(LightningBolt bolt) {
        drawing = null;
        if (!(bolt.level() instanceof ClientLevel level)) return;
        int rgb = at(level, bolt.getX(), bolt.getZ());
        if (rgb < 0) return;
        float r = (rgb >> 16 & 255) / 255.0F, g = (rgb >> 8 & 255) / 255.0F, b = (rgb & 255) / 255.0F;
        // as bright as vanilla's bluish white (its brightest component 0.5), in the colour's hue
        float scale = 0.5F / Math.max(0.05F, Math.max(r, Math.max(g, b)));
        drawing = new float[]{r * scale, g * scale, b * scale};
    }

    /** {@code LightningBoltRenderer.render}'s return. */
    public static void endBolt() {
        drawing = null;
    }

    /** One colour component (0 red, 1 green, 2 blue) of the bolt being drawn; vanilla's if it has no colour. */
    public static float component(int i, float vanilla) {
        float[] c = drawing;
        return c != null ? c[i] : vanilla;
    }

    /** {@code ClientLevel.getSkyColor}: a flash after a coloured bolt takes the bolt's colour. */
    static Vec3 tintSky(ClientLevel level, Vec3 color, float partialTick) {
        if (flashColor < 0 || level.getSkyFlashTime() <= 0) return color;
        if (level.getGameTime() - flashAt > FLASH_TICKS) {
            flashColor = -1;
            return color;
        }
        float f = Mth.clamp(level.getSkyFlashTime() - partialTick, 0.0F, 1.0F) * SKY_SHARE;
        double r = (flashColor >> 16 & 255) / 255.0, g = (flashColor >> 8 & 255) / 255.0, b = (flashColor & 255) / 255.0;
        return new Vec3(Mth.lerp(f, color.x, r), Mth.lerp(f, color.y, g), Mth.lerp(f, color.z, b));
    }
}
