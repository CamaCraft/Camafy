package net.camacraft.camafy.client.worldborder;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.client.Minecraft;

/**
 * The game's world border drawn with VS Genesis (0.1.143, patch {@code world_border_far_plane}). The border's walls
 * ({@code LevelRenderer.renderWorldBorder}) reach from the far plane's distance below the camera to the same distance
 * above it, and their texture runs along that height: {@code GameRenderer.getDepthFar()}. VS Genesis answers that with
 * infinity for every world (its planets and stars must not be cut off), so every wall went from minus to plus infinity,
 * the GPU dropped the quads, and the border was never seen: only the red vignette near it said it was there. The height
 * is taken from the render distance as the game does without Genesis (four times the view distance in blocks) whenever
 * the far plane is not a finite number. {@code mixin.client.worldborder.WorldBorderHeightMixin}.
 */
public final class WorldBorderHeight {
    public static final String PATCH = "world_border_far_plane";
    private static volatile Boolean on;

    private WorldBorderHeight() {}

    /** The half height of the border's walls: the far plane's distance when it is a finite number, else the game's own. */
    public static double finite(double far) {
        if (far > 0.0 && far < 1.0E7) return far;
        Boolean o = on;
        if (o == null) on = o = Patches.isOn(PATCH);
        if (!o) return far;
        return Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0 * 4.0;
    }
}
