package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.ViewportEvent;

import java.util.Locale;

/**
 * The terrain fog the local weather pulled in during the current fog setup, for whoever sets fog after Forge's
 * event has been applied, and how far the weather is into pulling it. Distant Horizons (its {@code enableVanillaFog}
 * option, off by default) pushes vanilla's fog to infinity at the end of every {@code FogRenderer.setupFog}, after
 * the weather's fog had been applied, so a weather that closed the view to 64 blocks had no fog at all with DH; and
 * DH's LOD terrain drew with DH's own far fog, so distant hills showed through the weather.
 * {@code mixin.client.FogRendererDistantHorizonsMixin} puts the weather fog back after DH, and
 * {@link net.camacraft.camafy.client.weather.dh.DistantHorizonsWeatherFog} closes DH's LOD fog in with it. Switch
 * {@code render.weatherFogWithDistantHorizons}.
 *
 * <p><b>Weights (0.1.42).</b> Vanilla's fog can't reach past the render distance, so a weather's pull is always a
 * move from the render distance (192 blocks at 12 chunks) to the weather's view (160 in heavy rain, 64 in a storm),
 * and the first frame a weather touched the fog that pull, however slight, told DH to fog its LODs out at the render
 * distance: every LOD vanished the moment a cell was entered, and the fog snapped. A renderer now says how far
 * along its pull it is ({@link #pull}: the weight, and the view it closes to at full strength, in blocks, which may
 * be past the render distance) or by what factor it scales the view ({@link #scale}); the fog a far-seeing renderer
 * should draw is then blended from its own fog toward the weather's by that weight ({@link #blend}), in log space,
 * so the LODs close in with the cell's edge and open out again on leaving. A weather that changes the fog without
 * saying how far along it is (another mod's) is taken by how far it moved vanilla's fog: a pull of 15% of the render
 * distance counts as whole.
 *
 * @since 0.1.41
 */
public final class WeatherFog {
    /** A pull of this share of the render distance by a renderer that reports no weight is taken as whole. */
    private static final float UNREPORTED_WHOLE_PULL = 0.15F;
    private static final int MAX_PULLS = 8;

    private static boolean active;
    private static float near, far, baseNear, baseFar;

    // What the renderers reported during the event being handled, then the latest terrain setup's.
    private static int pending, pulls;
    private static final float[] pendingWeight = new float[MAX_PULLS], pendingNear = new float[MAX_PULLS], pendingFar = new float[MAX_PULLS];
    private static final float[] pullWeight = new float[MAX_PULLS], pullNear = new float[MAX_PULLS], pullFar = new float[MAX_PULLS];
    private static float pendingScale = 1.0F, scale = 1.0F;
    private static float weight;

    private WeatherFog() {}

    /** Called by the weather hooks before the renderers' fog hooks run. */
    static void beginEvent() {
        pending = 0;
        pendingScale = 1.0F;
    }

    /**
     * A weather renderer's fog hook says how far it is into pulling the view in: {@code weight} 0 to 1 (its cells'
     * intensity at the camera, shelter, the client's density setting...), toward a view of {@code farAtFull} blocks
     * whose haze starts at {@code nearAtFull} blocks (0 or less: at 8% of the view) at full strength, whatever the
     * render distance. Call it from the hook that pulls the fog, once per weather; the strongest pull decides.
     *
     * @since 0.1.42
     */
    public static void pull(float weight, float nearAtFull, float farAtFull) {
        if (!(weight > 0.0F) || !(farAtFull > 0.0F)) return;
        if (pending >= MAX_PULLS) return;
        pendingWeight[pending] = Math.min(1.0F, weight);
        pendingFar[pending] = farAtFull;
        pendingNear[pending] = nearAtFull > 0.0F ? Math.min(nearAtFull, farAtFull * 0.9F) : farAtFull * 0.08F;
        pending++;
    }

    /**
     * A weather renderer's fog hook says it scales the whole view by {@code factor} (0.85: 15% nearer), whatever
     * the render distance, as a heatwave's shimmer does. Factors multiply.
     *
     * @since 0.1.42
     */
    public static void scale(float factor) {
        if (!(factor > 0.0F) || factor >= 1.0F) return;
        pendingScale *= factor;
    }

    /** Called by the weather hooks after every {@code RenderFog} event, with whether a weather changed the fog. */
    static void afterEvent(ViewportEvent.RenderFog event, boolean changed) {
        afterEvent(event, changed, event.getNearPlaneDistance(), event.getFarPlaneDistance());
    }

    static void afterEvent(ViewportEvent.RenderFog event, boolean changed, float nearBefore, float farBefore) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;
        active = changed;
        near = event.getNearPlaneDistance();
        far = event.getFarPlaneDistance();
        baseNear = nearBefore;
        baseFar = farBefore;
        pulls = 0;
        scale = 1.0F;
        weight = 0.0F;
        if (!changed) return;
        if (pending == 0 && pendingScale >= 1.0F) {
            // a weather that didn't say: by how far it moved vanilla's fog
            float w = baseFar > 0.0F ? Mth.clamp((baseFar - far) / (baseFar * UNREPORTED_WHOLE_PULL), 0.0F, 1.0F) : 1.0F;
            if (w > 0.0F) {
                pullWeight[0] = w;
                pullNear[0] = near;
                pullFar[0] = far;
                pulls = 1;
                weight = w;
            }
            return;
        }
        for (int i = 0; i < pending; i++) {
            pullWeight[i] = pendingWeight[i];
            pullNear[i] = pendingNear[i];
            pullFar[i] = pendingFar[i];
            weight = Math.max(weight, pendingWeight[i]);
        }
        pulls = pending;
        scale = pendingScale;
        if (scale < 1.0F) weight = Math.max(weight, 1.0F - scale);
    }

    /** Whether the latest terrain fog setup carries a weather's fog, and the switch is on. */
    public static boolean active() {
        return active && CamafyClientConfig.weatherFogWithDistantHorizons();
    }

    /** Where that fog starts, blocks. */
    public static float near() {
        return near;
    }

    /** Where that fog is whole, blocks. */
    public static float far() {
        return far;
    }

    /** Where vanilla's fog started before the weather, blocks. @since 0.1.42 */
    public static float baseNear() {
        return baseNear;
    }

    /** Where vanilla's fog was whole before the weather (the render distance), blocks. @since 0.1.42 */
    public static float baseFar() {
        return baseFar;
    }

    /** The strongest weight reported (or taken) for the latest setup, 0 to 1. @since 0.1.42 */
    public static float weight() {
        return weight;
    }

    /**
     * The fog a renderer that sees past the render distance (Distant Horizons' LODs) should draw this frame: from
     * its own fog, starting at {@code ownNear} and whole at {@code ownFar} blocks, toward each weather's pull by that
     * pull's weight, in log space (a view closing from 4,000 blocks to 64 passes 500 half way), the nearest result
     * winning, then the scalings. Null when no weather fog is in effect (draw your own).
     *
     * @return {start, end, weight} in blocks, or null
     * @since 0.1.42
     */
    public static float[] blend(float ownNear, float ownFar) {
        if (!active() || !(ownFar > 1.0F)) return null;
        // the fog changed in some way that isn't a pull (its shape, its start alone): the far renderer keeps its own
        if (pulls == 0 && scale >= 1.0F) return null;
        float n = Math.max(0.0F, Math.min(ownNear, ownFar * 0.95F));
        float f = ownFar;
        float w = 0.0F;
        for (int i = 0; i < pulls; i++) {
            float pw = pullWeight[i];
            float pf = logLerp(pw, ownFar, pullFar[i]);
            if (pf < f) {
                f = pf;
                n = logLerp(pw, Math.max(0.5F, n), Math.max(0.5F, pullNear[i]));
            }
            w = Math.max(w, pw);
        }
        if (scale < 1.0F) {
            f *= scale;
            n *= scale;
        }
        f = Math.max(2.0F, f);
        n = Math.max(0.0F, Math.min(n, f * 0.95F));
        return new float[]{n, f, w};
    }

    private static float logLerp(float t, float from, float to) {
        return (float) Math.exp(Mth.lerp(t, Math.log(Math.max(0.5, from)), Math.log(Math.max(0.5, to))));
    }

    /** For the harness: the latest setup, as "weather near-far (base near-far) w=weight pulls=n scale=s". */
    public static String describe() {
        return String.format(Locale.ROOT, "%s %.1f-%.1f (%.1f-%.1f) w=%.3f pulls=%d scale=%.2f",
                active ? "weather" : "plain", near, far, baseNear, baseFar, weight, pulls, scale);
    }
}
