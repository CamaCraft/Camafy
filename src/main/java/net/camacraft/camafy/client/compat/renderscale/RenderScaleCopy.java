package net.camacraft.camafy.client.compat.renderscale;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11;

/**
 * RenderScale's finished picture replaces what is on the screen's target (0.1.167, patch {@code renderscale_opaque_copy}).
 *
 * <p>RenderScale 2.0.0-beta.1 draws the world into a target of its own and copies it onto the game's at the end of
 * {@code GameRenderer.renderLevel} with {@code blitToScreen(width, height, false)}: the last argument leaves blending as the
 * frame happened to leave it, where the game's own copy switches it off. With blending on (VMod's physgun beam, drawn
 * after the world, leaves it on; so may anything else drawn last) the picture is laid over the old one by its alpha, and
 * the game's target is never cleared, since the frame's clear goes to RenderScale's. Wherever something see-through was the
 * last thing drawn over the sky (a glow, the dawn's colours, a cloud) the alpha is under 1 and the frames before show
 * through: trails in the sky, and only there, for as long as a ship was held.
 *
 * <p>Blending is switched off before that copy, as vanilla does ({@code mixin.client.renderscale.RenderScaleCopyMixin}).
 */
public final class RenderScaleCopy {
    /** For the harness: leaves blending as RenderScale finds it while true, for a comparison in one session. */
    private static volatile boolean forcedOff;
    private static long copies, foundBlending;

    private RenderScaleCopy() {
    }

    /** RenderScale is about to copy its picture onto the game's target. */
    public static void beforeCopy() {
        copies++;
        if (GL11.glIsEnabled(GL11.GL_BLEND)) foundBlending++;
        if (!forcedOff) RenderSystem.disableBlend();
    }

    public static void forceOff(boolean off) {
        forcedOff = off;
    }

    /** Copies so far, and those that found blending on (for the harness). */
    public static long copies() {
        return copies;
    }

    public static long foundBlending() {
        return foundBlending;
    }
}
