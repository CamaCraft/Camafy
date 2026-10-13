package net.camacraft.camafy.client.weather;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;

import java.util.UUID;

/**
 * Coloured lightning (0.1.38): a weather renderer may give the lightning in its cells a colour
 * ({@link WeatherRenderer#boltColor}, More Weathers' coloured thunderstorms), and since 0.1.39 a colour per strike
 * ({@link WeatherRenderer#boltColor(net.camacraft.camafy.weather.WeatherCell, long)}: a storm's flashes need not all be
 * alike). Vanilla's bolts that strike inside such a cell are drawn in it ({@code mixin.client.LightningBoltColourMixin}:
 * the colour of each of the bolt's quads, which vanilla draws additive at 0.45/0.45/0.5), the sky flash a bolt sets off
 * takes it ({@link #tintSky}, on top of vanilla's white flash in {@code ClientLevel.getSkyColor}), and since 0.1.39 so
 * does the light the flash throws on the world ({@link #tintLightmap}, {@code mixin.client.LightTextureBoltFlashMixin}:
 * vanilla's flash lifts the sky light to full, white; the lightmap's sky-lit cells move toward the colour the way Space
 * Events' meteor flashes tint them). A strike's colour comes from its seed (a vanilla bolt's: its UUID, the same on
 * every client), so every player sees the same. Mods that draw their own bolts (More Weathers' distant strikes) ask
 * {@link #at} for the colour and call {@link #flashed} when they flash the sky. No renderer gives a colour unless its
 * mod asks, so nothing changes without one. Render thread.
 */
public final class BoltColours {
    /** A flash takes its bolt's colour for this many ticks after the bolt (vanilla's bolt flickers for up to about 8). */
    private static final int FLASH_TICKS = 12;
    /** How far the sky moves toward the colour at the flash's height (vanilla's white flash: 0.45). */
    private static final float SKY_SHARE = 0.55F;
    /** How far the sky-lit cells of the lightmap move toward the colour at the flash's height. */
    private static final float LIGHT_SHARE = 0.7F;

    /** The bolt being drawn: its colour as components scaled to vanilla's bolt brightness, or null. */
    private static float[] drawing;
    private static int flashColor = -1;
    private static long flashAt = Long.MIN_VALUE;

    private BoltColours() {}

    /** The lightning colour where a bolt strikes at {@code (x, z)} ({@code 0xRRGGBB}), or -1 for vanilla's. */
    public static int at(ClientLevel level, double x, double z) {
        return at(level, x, z, 0L);
    }

    /**
     * The colour of the strike with this seed at {@code (x, z)} ({@code 0xRRGGBB}), or -1 for vanilla's.
     *
     * @since 0.1.39
     */
    public static int at(ClientLevel level, double x, double z, long seed) {
        if (level != Minecraft.getInstance().level || !Minecraft.getInstance().isSameThread()) return -1;
        ClientWeatherState state = ClientWeatherHooks.state();
        if (state == null) return -1;
        for (ClientCell c : state.cells) {
            if (c.renderer == null || !c.containsColumn(x, z)) continue;
            try {
                int rgb = c.renderer.boltColor(c, seed);
                if (rgb >= 0) return rgb & 0xFFFFFF;
            } catch (RuntimeException e) {
                LogOnce.error(Camafy.LOGGER, "bolt-colour:" + c.typeId, "Weather renderer for {} failed in boltColor; only this is logged once", c.typeId, e);
            }
        }
        return -1;
    }

    /** A vanilla bolt's seed for its colour: from its UUID, which every client has the same. */
    static long seedOf(LightningBolt bolt) {
        UUID id = bolt.getUUID();
        return id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 17);
    }

    /** A mod's own bolt of this colour (-1: vanilla's) flashed the sky now. */
    public static void flashed(int rgb) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        flashColor = rgb;
        flashAt = level.getGameTime();
    }

    /** A bolt arrived on this client: the flash it sets off takes its colour (or vanilla's white). */
    static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof LightningBolt bolt)) return;
        if (!(event.getLevel() instanceof ClientLevel level)) return;
        flashed(at(level, bolt.getX(), bolt.getZ(), seedOf(bolt)));
    }

    /** {@code LightningBoltRenderer.render}'s head: the colour for this bolt's quads. */
    public static void beginBolt(LightningBolt bolt) {
        drawing = null;
        if (!(bolt.level() instanceof ClientLevel level)) return;
        int rgb = at(level, bolt.getX(), bolt.getZ(), seedOf(bolt));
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

    /** The coloured flash's strength now, 0 to 1 (0: none, or a white one). */
    private static float flash(ClientLevel level, float partialTick) {
        if (flashColor < 0 || level.getSkyFlashTime() <= 0) return 0.0F;
        if (level.getGameTime() - flashAt > FLASH_TICKS) {
            flashColor = -1;
            return 0.0F;
        }
        return Mth.clamp(level.getSkyFlashTime() - partialTick, 0.0F, 1.0F);
    }

    /** {@code ClientLevel.getSkyColor}: a flash after a coloured bolt takes the bolt's colour. */
    static Vec3 tintSky(ClientLevel level, Vec3 color, float partialTick) {
        float f = flash(level, partialTick) * SKY_SHARE;
        if (f <= 0.0F) return color;
        double r = (flashColor >> 16 & 255) / 255.0, g = (flashColor >> 8 & 255) / 255.0, b = (flashColor & 255) / 255.0;
        return new Vec3(Mth.lerp(f, color.x, r), Mth.lerp(f, color.y, g), Mth.lerp(f, color.z, b));
    }

    /**
     * {@code LightTexture.updateLightTexture}, before the lightmap is uploaded: while a coloured flash lights the sky,
     * each cell moves toward the colour by how much sky light it has (Space Events' meteor flash: the colour pushed a
     * third of the way to white so it still reads as light). The two brightest steps of the full-bright corner are left
     * alone (the interface's text is drawn with it).
     *
     * @since 0.1.39
     */
    public static void tintLightmap(ClientLevel level, NativeImage pixels, float partialTick) {
        float f = flash(level, partialTick) * LIGHT_SHARE;
        if (f <= 0.0F) return;
        float tr = Mth.lerp(0.35F, (flashColor >> 16 & 255) / 255.0F, 1.0F);
        float tg = Mth.lerp(0.35F, (flashColor >> 8 & 255) / 255.0F, 1.0F);
        float tb = Mth.lerp(0.35F, (flashColor & 255) / 255.0F, 1.0F);
        for (int sky = 1; sky < 16; sky++) {
            for (int block = 0; block < 16; block++) {
                float reach = 1.0F - Mth.clamp((Math.min(sky, block) - 13) / 2.0F, 0.0F, 1.0F);
                float k = f * (sky / 15.0F) * reach;
                if (k <= 0.0F) continue;
                int c = pixels.getPixelRGBA(block, sky);
                float r = (c & 255) / 255.0F, g = (c >> 8 & 255) / 255.0F, b = (c >> 16 & 255) / 255.0F;
                int nr = (int) (Mth.clamp(Mth.lerp(k, r, tr), 0.0F, 1.0F) * 255.0F);
                int ng = (int) (Mth.clamp(Mth.lerp(k, g, tg), 0.0F, 1.0F) * 255.0F);
                int nb = (int) (Mth.clamp(Mth.lerp(k, b, tb), 0.0F, 1.0F) * 255.0F);
                pixels.setPixelRGBA(block, sky, (c & 0xFF000000) | nb << 16 | ng << 8 | nr);
            }
        }
    }

    /** The coloured flash now, for the harness: its colour (-1: none) while it lights the sky. */
    public static int currentFlash() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && flash(level, 0.0F) > 0.0F ? flashColor : -1;
    }
}
