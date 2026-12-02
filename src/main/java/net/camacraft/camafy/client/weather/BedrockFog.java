package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.genesis.Celestials;
import net.camacraft.camafy.world.Dimensions;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;

import java.util.Locale;

/**
 * Bedrock fog (patch {@code bedrock_fog}, client option {@code render.bedrockFog}, 0.1.142): deep down near the bottom
 * of an overworld-kind world, away from the sky light, a fog closes the view in, as the void fog of the game's old
 * versions did. Its rule is theirs: {@code d = sky light / 16 + (height above the bottom + 4) / 32}; below 1 the view is
 * {@code 100 d²} blocks, at least {@value #MIN_VIEW}. In the dark that starts about 28 blocks above the world's bottom
 * and is some 11 blocks with the eye 6.6 above it (standing on the bedrock); a shaft or ravine open to the sky lifts it
 * (sky light 15 alone puts {@code d} near 1). The fog's colour is vanilla's own, which already goes to black below 32
 * blocks above the bottom (its clear-colour scale), so the distance fades into the dark.
 *
 * <p>It comes in over the first fifth of {@code d} below 1 (no fog snapping in at a hundred blocks) and, in log space,
 * toward its view, so it closes as smoothly as it deepens. The sky light term is eased over about half a second (a step
 * of one level moved the view by up to six blocks at once). It goes through {@link WeatherFog} like a weather's pull, so
 * with Distant Horizons the chunks within the render distance and the LODs beyond close in together (DH pushes vanilla's
 * fog away otherwise), and it leaves the fog alone wherever vanilla's own fog takes over (water, lava, powder snow,
 * blindness, darkness: {@link ClientWeatherHooks#vanillaFogTakesOver}). A weather fog in the same place is drawn with it,
 * the nearer winning.
 *
 * <p>Where: a world of the overworld kind ({@link Dimensions#kind}: the overworld, Multiworld's and Genesis' overworld
 * worlds), with sky light and no ceiling, not Genesis' space, and not superflat (vanilla's own rule for darkening the fog
 * there). Not for a player in creative or spectator, as in the old versions. Costs one light read per frame.
 *
 * @since 0.1.142
 */
public final class BedrockFog {
    /** The nearest the fog ever closes, blocks. */
    static final float MIN_VIEW = 5.0F;
    /** The view at {@code d} = 1, blocks (where it starts). */
    static final float FULL_VIEW = 100.0F;
    /** Where the haze starts, as a share of the view. */
    static final float START = 0.3F;
    /** The span of {@code d} below 1 over which the fog comes in. */
    private static final float COME_IN = 0.2F;
    /** How fast the sky light term follows, per second. */
    private static final double EASE_PER_SECOND = 4.0;

    private static ClientLevel easedLevel;
    private static float easedSky = Float.NaN;
    private static long easedAt;
    // this event's fog
    private static float d = 2.0F, weight, view;

    private BedrockFog() {}

    /** Whether the bedrock fog closes in for this terrain fog event (works it out; {@link #apply} then sets it). */
    static boolean wanted(ViewportEvent.RenderFog event) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return false;
        weight = 0.0F;
        d = 2.0F;
        if (!CamafyClientConfig.bedrockFog()) return false;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Camera camera = event.getCamera();
        if (level == null || camera == null) return false;
        if (camera.getEntity() instanceof Player p && (p.isCreative() || p.isSpectator())) return false;
        if (!applies(level)) return false;
        Vec3 cam = camera.getPosition();
        float sky = level.getBrightness(LightLayer.SKY, BlockPos.containing(cam)) / 16.0F;
        long now = System.nanoTime();
        if (level != easedLevel || Float.isNaN(easedSky) || now - easedAt > 2_000_000_000L) {
            easedSky = sky;
        } else {
            easedSky += (float) ((sky - easedSky) * (1.0 - Math.exp(-EASE_PER_SECOND * (now - easedAt) / 1.0E9)));
        }
        easedLevel = level;
        easedAt = now;
        d = (float) (easedSky + (cam.y - level.getMinBuildHeight() + 4.0) / 32.0);
        if (d >= 1.0F) return false;
        view = Math.max(MIN_VIEW, FULL_VIEW * Math.max(0.0F, d) * Math.max(0.0F, d));
        float t = Mth.clamp((1.0F - d) / COME_IN, 0.0F, 1.0F);
        weight = t * t * (3.0F - 2.0F * t);
        return weight > 0.0F;
    }

    /** Closes the fog in for this event ({@link #wanted} said so), and tells {@link WeatherFog} for far renderers. */
    static void apply(ViewportEvent.RenderFog event) {
        if (weight <= 0.0F) return;
        float baseFar = event.getFarPlaneDistance(), baseNear = event.getNearPlaneDistance();
        float far = logLerp(weight, baseFar, Math.min(baseFar, view));
        if (!(far < baseFar)) return;
        float near = Math.min(Mth.lerp(weight, baseNear, far * START), far * 0.9F);
        event.setFarPlaneDistance(Math.max(2.0F, far));
        event.setNearPlaneDistance(Math.max(0.0F, near));
        WeatherFog.pull(weight, view * START, view);
    }

    /** Whether the world has a bottom the fog belongs to. */
    static boolean applies(ClientLevel level) {
        if (!level.dimensionType().hasSkyLight() || level.dimensionType().hasCeiling()) return false;
        if (Dimensions.kind(level) != Dimensions.Kind.OVERWORLD) return false;
        if (Celestials.isSpace(level)) return false;
        // superflat: vanilla doesn't darken the fog there either
        return level.getLevelData().getClearColorScale() < 1.0;
    }

    private static float logLerp(float t, float from, float to) {
        return (float) Math.exp(Mth.lerp(t, Math.log(Math.max(0.5, from)), Math.log(Math.max(0.5, to))));
    }

    /** For the harness: "d x weight w view v sky s". */
    public static String describe() {
        return String.format(Locale.ROOT, "d %.3f weight %.3f view %.1f sky %.3f", d, weight, view, easedSky);
    }
}
