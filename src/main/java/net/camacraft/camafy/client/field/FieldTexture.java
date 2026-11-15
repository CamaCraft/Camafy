package net.camacraft.camafy.client.field;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.Camafy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/**
 * The energy wall's stripes, drawn here rather than read from a file: a 32-pixel tile of soft diagonal bands (white,
 * the band's strength in the alpha), filtered smoothly, so a stripe has no hard pixel edge near the camera and blends
 * into the sheet farther off. The tile repeats seamlessly in both directions. Made once, on the render thread, the
 * first time a field is drawn.
 *
 * @since 0.1.100
 */
final class FieldTexture {
    static final ResourceLocation ID = Camafy.id("field/energy_wall");
    private static final int SIZE = 32;
    /** Pixels between two bands, along the diagonal's axis (x + y). */
    private static final int PERIOD = 16;
    private static boolean made;

    private FieldTexture() {}

    static ResourceLocation get() {
        if (!made) {
            made = true;
            NativeImage image = new NativeImage(SIZE, SIZE, false);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    // the phase across a band, 0 to 1, and a smooth bump about its middle
                    double phase = (((x + y) % PERIOD) + 0.5) / PERIOD;
                    double bump = 0.5 + 0.5 * Math.cos(2.0 * Math.PI * (phase - 0.5));
                    double band = Math.pow(bump, 2.2);
                    int alpha = (int) Math.round(255 * Math.min(1.0, band));
                    image.setPixelRGBA(x, y, (alpha << 24) | 0x00FFFFFF);
                }
            }
            DynamicTexture texture = new DynamicTexture(image);
            texture.setFilter(true, false);
            Minecraft.getInstance().getTextureManager().register(ID, texture);
        }
        return ID;
    }
}
