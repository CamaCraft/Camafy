package net.camacraft.camafy.client.render;

/**
 * The vertical field of view a panorama's cube is drawn with on a screen wider than 16:9 (patch
 * {@code panorama_wide_fov}, 0.1.130). The game's {@code CubeMap.render} (its own title screen and every screen Panorama
 * Screens puts the panorama behind) and FancyMenu's panorama renderer set a fixed vertical field of view (85 degrees,
 * FancyMenu's {@code fov} 90) and take the width from the window's shape, so the cube is drawn wider the wider the
 * window: 117 degrees across at 16:9, 131 at 3440 by 1440 (FancyMenu's: 121 and 134). The left and right edges of
 * such a picture look 65 degrees off its axis, where the cube's faces are drawn about 5.8 times wider than in the
 * middle (3.7 at 16:9): streaks pointing at the corners, the seams between the faces in view, and the panorama stops
 * reading as a view.
 *
 * <p>On a window wider than 16:9 the vertical field of view is narrowed until the width is what it is at 16:9: the
 * same view as at 16:9 with its top and bottom cut off, never stretched further. At 16:9 and narrower nothing changes.
 */
public final class PanoramaFov {
    /** The widest shape a panorama is drawn wider for. */
    public static final float REFERENCE_ASPECT = 16.0F / 9.0F;

    private PanoramaFov() {}

    /** {@code fovy} (radians) for a window of {@code aspect} (width over height), limited as above. */
    public static float limitedFovy(float fovy, float aspect) {
        if (!(aspect > REFERENCE_ASPECT) || !(fovy > 0.0F) || !(fovy < (float) Math.PI) || Float.isInfinite(aspect)) return fovy;
        double halfWidthTan = Math.tan(fovy / 2.0) * REFERENCE_ASPECT;
        return (float) (2.0 * Math.atan(halfWidthTan / aspect));
    }
}
