package net.camacraft.camafy.client.weather;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.util.log.LogOnce;
import net.camacraft.camafy.weather.Weathers;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;

/**
 * Storm clouds ({@code render.stormClouds}): the clouds over each weather cell take the cell's {@link CloudShade},
 * fading into the plain clouds round it, wherever the camera is; so a storm shows from as far as clouds are drawn
 * and its dark patch drifts with it. Done in the cloud shader: while {@code LevelRenderer.renderLevel} draws the
 * clouds (one pass, or one per eye under Vivecraft), the shader the cloud renderer asks for is swapped for a copy
 * that also darkens each fragment by the nearest cells (at most {@link #MAX_CELLS}, sent as uniforms relative to
 * the camera): vanilla's and Backported Clouds' {@code position_tex_color_normal}, Embeddium's {@code clouds}.
 * The clouds' base colour is then the background weather's (the camera's cells would darken every cloud alike),
 * as soon as a pass has been shaded. Not under a shader pack: Oculus draws its clouds with the pack's program.
 *
 * <p>Clouds in weather fog ({@code render.cloudsInWeatherFog}, 0.1.37): the same shaders also fade the clouds into
 * the fog a weather pulled in this frame ({@link #weatherFog}, from the terrain fog), by their real distance from the
 * camera, to {@value #CLOUD_FOG_REACH} times that fog's reach, by how far the weather pulled it in. The cloud
 * renderers set their own fog for the clouds (Embeddium's and Backported Clouds' reach far past the view, vanilla's
 * is flat), so in heavy fog the clouds overhead showed as plainly as in clear weather. Since 0.1.38 only a weather
 * that covers the sky ({@code WeatherType.skyCover}: heavy fog, smog, a blizzard's whiteout) hides them by their distance
 * through the air; in rain and thunderstorms the clouds fade by their distance across the ground, to at least twice
 * their height over the camera, so the cloud base overhead stays and only the far clouds go (0.1.37 faded every
 * cloud 130 blocks up in a thunderstorm's fog: no clouds at all over a storm). A storm's shade also thickens its
 * clouds to opaque, so at night the stars no longer show through a storm (vanilla's clouds are 80% opaque). The cloud
 * renderers' own fog is taken from the terrain fog, which the weather pulled in (More Weathers' rain fog: 64 blocks in
 * a thunderstorm, cylindrical, so every cloud over 64 blocks up was fogged out too): the vanilla-path shader scales it
 * back to the fog before the weather ({@code CamafyFogScale}) and leaves the weather's part to the fade above
 * (Embeddium's cloud renderer sets its clouds' fog from the cloud distance, so its shader needs no scale).
 *
 * <p>Backported Clouds' fade toward the horizon (1.0.5, 0.1.54): the copies also carry its fade (1.21.6+'s clouds: the
 * opacity falls with the distance from the camera, gone at the fog end the renderer set, no tint toward the fog
 * colour) and draw with it whenever Backported Clouds says the cloud pass has it ({@code CloudFade.style()}, read by
 * reflection), so a storm's shade and the weather's fog sit on the same clouds the renderer would have drawn.
 *
 * <p>Storm tops ({@code render.stormCloudsWhiteFromAbove}, 0.1.78): a storm's grey is its shaded base, seen from under it. From
 * above the camera sees the sunlit top, so a cloud the camera is over loses the shade of a weather that rains or thunders, over
 * {@link #TOP_REACH} blocks, and keeps its thickness: a storm goes from dark to white as one climbs past it, and meets the white
 * storms Backported Clouds draws on the planet from space. Smog, dust and ash are the colour they are from anywhere; their shade's
 * amount goes to the shader negative to say so.
 *
 * <p>Render thread only.
 *
 * @since 0.1.36
 */
public final class CloudShading {
    /**
     * Cells shaded at once; each is two vec4 uniforms. Until 0.1.38 the 8 nearest by their edge: with storms starting all
     * round the player (More Weathers' far starts, a system being three to five cells: rings, hail, gales) a crowd of
     * small cells near the camera pushed a big storm out, so its clouds stayed white until the player came close. Now
     * 16, chosen by how much of the view they shade ({@link #priority}).
     */
    static final int MAX_CELLS = 16;
    /** Cells further than this past their edge don't shade (beyond any cloud distance). */
    private static final double MAX_RANGE = 4096.0;
    /**
     * The shade is full inside this share of the cell's radius and gone at {@link #OUTER} times it: a wide, soft
     * transition from a storm's clouds to the plain clouds round it (until 0.1.54 full to about 0.6 to 0.9 of the
     * radius and gone at 1.12: the storm's edge showed as a seam in the sky, the owner's judgement 2026-10-26).
     */
    private static final float INNER = 0.5F;
    /** The shade is gone at this share of the radius (well past the cell's edge: storm clouds overhang their rain). */
    private static final float OUTER = 1.6F;
    /** Blocks over a cloud at which a rain cloud has lost its shade. */
    private static final float TOP_REACH = 24.0F;
    /** Clouds are gone in weather fog at this many times the fog's reach (the terrain fog's end). */
    static final float CLOUD_FOG_REACH = 1.5F;

    private static @Nullable ShaderInstance vanilla, sodium;
    private static final float[] CELLS = new float[MAX_CELLS * 4];
    private static final float[] SHADES = new float[MAX_CELLS * 4];
    private static final Matrix4f INVERSE_VIEW = new Matrix4f();
    private static int cellCount;
    private static boolean inPass, usable, shadesCells;
    private static long pass, shadedPass = Long.MIN_VALUE;
    private static int shadedTotal, lastCellCount;
    /** The weather fog of the next cloud pass (near, far, how far the weather pulled it in, 0 to 1), and this pass's uniform (with the sky cover at the camera). */
    private static float fogNear, fogFar, fogAmount, fogScale = 1.0F;
    private static long fogForPass = Long.MIN_VALUE;
    private static final float[] CLOUD_FOG = new float[4];
    /** This pass's scale back to the fog before the weather pulled it in (1: none), for the cloud renderer's own fog. */
    private static float cloudFogScale = 1.0F;
    /**
     * The fade the cloud renderer draws this pass with (0.1.54): Backported Clouds' {@code CloudFade.style()}, 1 for its
     * fade toward the horizon (1.21.6+'s clouds: the opacity falls with the distance from the camera, gone at the fog end,
     * no tint), 0 for the renderer's own fog. The storm shaders are copies of the renderers' shaders, so they fade the
     * same way the renderer would have ({@code CamafyCloudFade}).
     */
    private static int cloudFade;
    /** This pass's {@link #TOP_REACH}, 0 with the option off. */
    private static float stormTops;
    private static @Nullable MethodHandle fadeStyle;
    private static boolean fadeLookedUp;
    /**
     * Backported Clouds' planet below (1.0.6, Camafy 0.1.61): VS Genesis' planet under the camera as its cloud shaders see it
     * ({@code PlanetBelow.current()}: the cube's centre from the camera in world axes, half extent, fade-in; all 0 without one),
     * read by reflection once a pass. The storm shaders carry its fade ({@code CamafyPlanetBelowAlpha}; since 0.1.62 the clouds
     * fade out with the planet's fade-in by distance, as in Backported Clouds 1.0.7's own shaders, where 0.1.61 cut them to its outline).
     */
    private static final float[] NO_PLANET = new float[6];
    private static float[] planetBelow = NO_PLANET;
    private static @Nullable MethodHandle planetBelowCurrent;
    private static boolean planetLookedUp;

    private CloudShading() {}

    /** Backported Clouds' fade style for the cloud pass, by reflection (it is optional); 0 without it. */
    private static int fadeStyle() {
        if (!fadeLookedUp) {
            fadeLookedUp = true;
            if (ModPresence.isLoaded("backportedclouds")) {
                try {
                    Class<?> fade = Class.forName("net.camacraft.backportedclouds.CloudFade");
                    fadeStyle = MethodHandles.publicLookup().findStatic(fade, "style", MethodType.methodType(int.class));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    Camafy.LOGGER.warn("Weather: Backported Clouds' cloud fade couldn't be read ({}); storm clouds keep the renderer's fog", e.toString());
                }
            }
        }
        if (fadeStyle == null) return 0;
        try {
            return (int) fadeStyle.invokeExact();
        } catch (Throwable t) {
            fadeStyle = null;
            Camafy.LOGGER.warn("Weather: Backported Clouds' cloud fade failed; storm clouds keep the renderer's fog from now on", t);
            return 0;
        }
    }

    /** The fade the last cloud pass was drawn with (the harness reads it): 1 Backported Clouds' horizon fade, 0 the renderer's own. */
    public static int cloudFade() {
        return cloudFade;
    }

    /** The blocks over a cloud at which a rain cloud has lost its shade in the last cloud pass, 0 for never (the harness reads it). */
    public static float stormTopReach() {
        return stormTops;
    }

    /** Backported Clouds' planet below for the cloud pass, by reflection (it is optional); none without it. */
    private static float[] planetBelow() {
        if (!planetLookedUp) {
            planetLookedUp = true;
            if (ModPresence.isLoaded("backportedclouds")) {
                try {
                    Class<?> planet = Class.forName("net.camacraft.backportedclouds.PlanetBelow");
                    planetBelowCurrent = MethodHandles.publicLookup().findStatic(planet, "current", MethodType.methodType(float[].class));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    // Backported Clouds before 1.0.6: no planet below to end the clouds at
                    planetBelowCurrent = null;
                }
            }
        }
        if (planetBelowCurrent == null) return NO_PLANET;
        try {
            float[] p = (float[]) planetBelowCurrent.invokeExact();
            if (p == null || p.length < 5) return NO_PLANET;
            // Backported Clouds 1.0.11 adds the weight of the planet drawn as the ground
            return p.length >= 6 ? p : new float[]{p[0], p[1], p[2], p[3], p[4], 0.0F};
        } catch (Throwable t) {
            planetBelowCurrent = null;
            Camafy.LOGGER.warn("Weather: Backported Clouds' planet below failed; storm clouds no longer end at it from now on", t);
            return NO_PLANET;
        }
    }

    /** The planet below the last cloud pass's storm clouds ended at (the harness reads it): centre, half extent, alpha; "none" without one. */
    public static String describePlanetBelow() {
        float[] p = planetBelow;
        return p[4] <= 0f && p[5] <= 0f ? "none" : String.format(java.util.Locale.ROOT, "centre %.1f %.1f %.1f half %.1f alpha %.2f ground %.2f", p[0], p[1], p[2], p[3], p[4], p[5]);
    }

    static void registerShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(), new ResourceLocation(Camafy.MODID, "storm_clouds"),
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), s -> vanilla = s);
            event.registerShader(new ShaderInstance(event.getResourceProvider(), new ResourceLocation(Camafy.MODID, "storm_clouds_sodium"),
                    DefaultVertexFormat.POSITION_COLOR), s -> sodium = s);
        } catch (IOException | RuntimeException e) {
            vanilla = sodium = null;
            Camafy.LOGGER.warn("Weather: the storm cloud shaders didn't load ({}); clouds take one colour", e.toString());
        }
    }

    // ---- the pass -------------------------------------------------------------------------------

    /** {@code renderLevel}, just before it draws the clouds: what this pass shades. */
    public static void begin(PoseStack poseStack, Camera camera, float partialTick) {
        pass++;
        inPass = true;
        usable = false;
        shadesCells = false;
        cellCount = 0;
        boolean storms = CamafyClientConfig.stormClouds();
        boolean fog = fogForPass == pass && CamafyClientConfig.cloudsInWeatherFog();
        CLOUD_FOG[0] = fog ? fogNear : 0.0F;
        CLOUD_FOG[1] = fog ? fogFar * CLOUD_FOG_REACH : 0.0F;
        CLOUD_FOG[2] = fog ? fogAmount : 0.0F;
        CLOUD_FOG[3] = 0.0F;
        cloudFogScale = fog ? fogScale : 1.0F;
        cloudFade = fadeStyle();
        stormTops = CamafyClientConfig.stormCloudsWhiteFromAbove() ? TOP_REACH : 0.0F;
        planetBelow = planetBelow();
        if ((!storms && !fog) || ShaderPacks.inUse()) return;
        ClientWeatherState state = ClientWeatherHooks.state();
        if (state == null) return;
        try {
            poseStack.last().pose().invert(INVERSE_VIEW);
            Vec3 cam = camera.getPosition();
            // fog that covers the sky hides the clouds through the air, rain only toward the horizon (0.1.38)
            if (fog && Minecraft.getInstance().level != null) {
                CLOUD_FOG[3] = Weathers.skyCoverAt(Minecraft.getInstance().level, cam.x, cam.y, cam.z, partialTick);
                // the bedrock fog covers the sky as it closes in (0.1.151): its clouds go with the sky it hides
                CLOUD_FOG[3] = Math.max(CLOUD_FOG[3], BedrockFog.skyCover());
            }
            if (storms) {
                gather(state, cam.x, cam.z, partialTick);
            } else {
                for (int i = 0; i < MAX_CELLS; i++) {
                    put(CELLS, i, 0.0F, 0.0F, 0.0F, 1.0F);
                    put(SHADES, i, 1.0F, 1.0F, 1.0F, 0.0F);
                }
            }
            lastCellCount = cellCount;
            shadesCells = storms;
            usable = true;
        } catch (RuntimeException e) {
            LogOnce.error(Camafy.LOGGER, "storm-clouds", "Storm clouds failed; clouds take one colour this pass, only this is logged once", e);
        }
    }

    /** {@code renderLevel}, just after the clouds. */
    public static void end() {
        inPass = false;
        usable = false;
        shadesCells = false;
    }

    /**
     * {@code ClientWeatherHooks}: the weathers pulled this frame's terrain fog in from {@code before} to {@code far}
     * (starting at {@code near}); the next cloud pass fades its clouds into it ({@code render.cloudsInWeatherFog}),
     * fully once the weather has pulled the fog in to half its reach or less.
     *
     * @since 0.1.37
     */
    static void weatherFog(float near, float far, float before) {
        if (!(far < before - 0.5F) || !(before > 0.0F)) return;
        fogNear = Math.max(0.0F, near);
        fogFar = Math.max(fogNear + 1.0F, far);
        fogAmount = Math.min(1.0F, Math.max(0.0F, (1.0F - far / before) * 2.0F));
        fogScale = Math.min(64.0F, before / fogFar);
        fogForPass = pass + 1;
    }

    /** The last cloud pass's weather fog, for the harness: start, end (blocks), amount, sky cover. */
    public static String describeFog() {
        return String.format(java.util.Locale.ROOT, "%.1f-%.1f x%.2f cover %.2f", CLOUD_FOG[0], CLOUD_FOG[1], CLOUD_FOG[2], CLOUD_FOG[3]);
    }

    /**
     * Whether this cloud pass's base colour should be the background weather's: the clouds are shaded per cell,
     * this pass or the last (a cloud renderer that never asks for a shader Camafy swaps keeps the camera's colour).
     */
    static boolean colorsPerCell() {
        return inPass && usable && shadesCells && shadedPass >= pass - 1 && Minecraft.getInstance().isSameThread();
    }

    /** The cells shaded in the last cloud pass (the harness reads it). */
    public static int cellsShaded() {
        return lastCellCount;
    }

    /** The last pass's uniforms, for the harness: per cell its centre from the camera, radii, shade. */
    public static String describe() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lastCellCount; i++) {
            b.append(String.format(java.util.Locale.ROOT, "[%.0f,%.0f r%.0f-%.0f rgb %.2f %.2f %.2f x%.2f]", CELLS[i * 4], CELLS[i * 4 + 1],
                    CELLS[i * 4 + 2], CELLS[i * 4 + 3], SHADES[i * 4], SHADES[i * 4 + 1], SHADES[i * 4 + 2], SHADES[i * 4 + 3]));
        }
        return b.toString();
    }

    /** Draws done with a storm cloud shader since the game started (the harness reads it). */
    public static int shadedDraws() {
        return shadedTotal;
    }

    private static void gather(ClientWeatherState state, double camX, double camZ, float partialTick) {
        List<double[]> found = new ArrayList<>();
        for (ClientCell c : state.cells) {
            CloudShade shade;
            try {
                shade = c.renderer != null ? c.renderer.cloudShade(c) : CloudShade.fromProfile(c.profile());
            } catch (RuntimeException e) {
                LogOnce.error(Camafy.LOGGER, "cloud-shade:" + c.typeId, "Weather renderer for {} failed in cloudShade; only this is logged once", c.typeId, e);
                continue;
            }
            if (shade == null) continue;
            float amount = shade.amount() * c.peakIntensity();
            if (amount < 0.01F) continue;
            double dx = c.x(partialTick) - camX, dz = c.z(partialTick) - camZ;
            double radius = c.radius(partialTick);
            double edge = Math.sqrt(dx * dx + dz * dz) - radius * OUTER;
            if (edge > MAX_RANGE) continue;
            // full shade over the cell's core, fading from half its radius to well past its edge
            float inner = (float) (radius * INNER);
            boolean rainCloud = c.profile().rain() > 0.0F || c.profile().thunder() > 0.0F;
            found.add(new double[]{-priority(edge, radius * OUTER, amount), dx, dz, inner, radius * OUTER, shade.r(), shade.g(), shade.b(), rainCloud ? amount : -amount});
        }
        found.sort((a, b) -> Double.compare(a[0], b[0]));
        cellCount = Math.min(MAX_CELLS, found.size());
        for (int i = 0; i < MAX_CELLS; i++) {
            if (i < cellCount) {
                double[] f = found.get(i);
                put(CELLS, i, (float) f[1], (float) f[2], (float) f[3], (float) f[4]);
                put(SHADES, i, (float) f[5], (float) f[6], (float) f[7], (float) f[8]);
            } else {
                put(CELLS, i, 0.0F, 0.0F, 0.0F, 1.0F);
                put(SHADES, i, 1.0F, 1.0F, 1.0F, 0.0F);
            }
        }
    }

    /**
     * How much a cell matters to the clouds in view: its shade by its size as seen from the camera (its outer radius over
     * the distance to its edge, at most 1: a cell over the camera counts whole), so a big dark storm far off outranks a
     * small cell nearby (0.1.39; until then the nearest by edge won).
     */
    static double priority(double edge, double outer, float amount) {
        return amount * Math.min(1.0, outer / Math.max(1.0, edge));
    }

    private static void put(float[] a, int i, float x, float y, float z, float w) {
        a[i * 4] = x;
        a[i * 4 + 1] = y;
        a[i * 4 + 2] = z;
        a[i * 4 + 3] = w;
    }

    // ---- the shaders ------------------------------------------------------------------------------

    /** {@code GameRenderer.getPositionTexColorNormalShader}: vanilla's and Backported Clouds' cloud shader. */
    public static ShaderInstance vanillaShader(ShaderInstance original) {
        return swap(original, vanilla);
    }

    /** Embeddium's cloud renderer's draws. */
    public static ShaderInstance embeddiumShader(ShaderInstance original) {
        return swap(original, sodium);
    }

    private static ShaderInstance swap(ShaderInstance original, @Nullable ShaderInstance storm) {
        if (!inPass || !usable || storm == null || !Minecraft.getInstance().isSameThread()) return original;
        storm.safeGetUniform("CamafyInvView").set(INVERSE_VIEW);
        storm.safeGetUniform("CamafyCloudFog").set(CLOUD_FOG[0], CLOUD_FOG[1], CLOUD_FOG[2], CLOUD_FOG[3]);
        storm.safeGetUniform("CamafyFogScale").set(cloudFogScale);
        storm.safeGetUniform("CamafyCloudFade").set((float) cloudFade, 0.0F, 0.0F, 0.0F);
        storm.safeGetUniform("CamafyStormTops").set(stormTops);
        storm.safeGetUniform("CamafyPlanetBelow").set(planetBelow[0], planetBelow[1], planetBelow[2], planetBelow[3]);
        storm.safeGetUniform("CamafyPlanetBelowAlpha").set(planetBelow[4]);
        storm.safeGetUniform("CamafyPlanetGround").set(planetBelow[5]);
        for (int i = 0; i < MAX_CELLS; i++) {
            storm.safeGetUniform("CamafyStormCell" + i).set(CELLS[i * 4], CELLS[i * 4 + 1], CELLS[i * 4 + 2], CELLS[i * 4 + 3]);
            storm.safeGetUniform("CamafyStormShade" + i).set(SHADES[i * 4], SHADES[i * 4 + 1], SHADES[i * 4 + 2], SHADES[i * 4 + 3]);
        }
        shadedPass = pass;
        shadedTotal++;
        return storm;
    }
}
