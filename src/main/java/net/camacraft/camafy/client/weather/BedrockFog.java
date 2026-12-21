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
 * toward its view, so it closes as smoothly as it deepens. Since 0.1.159 {@code d} itself follows its target through two
 * smoothing stages in time ({@value #EASE_PER_SECOND} per second each: about seven tenths of the way in half a second,
 * all of it in a second, starting and stopping softly), from the eye as it is drawn this frame: a jump or a slow flight
 * across the line moves the fog by small steps both ways, and the fog's strength, its view, the sky's fog, the clouds'
 * cover and whether the sky is drawn all come from that one eased value. A step of the sky light (one level moved the
 * view by up to six blocks at once) is smoothed with it. {@code -Dcamafy.bedrockFogEase=false} gives 0.1.158's way back
 * (the height at once, only the sky light eased). It goes through {@link WeatherFog} like a weather's pull, so
 * with Distant Horizons the chunks within the render distance and the LODs beyond close in together (DH pushes vanilla's
 * fog away otherwise), and it leaves the fog alone wherever vanilla's own fog takes over (water, lava, powder snow,
 * blindness, darkness: {@link ClientWeatherHooks#vanillaFogTakesOver}). A weather fog in the same place is drawn with it,
 * the nearer winning.
 *
 * <p>The sky (0.1.151): it is fogged with the terrain, its fog's end pulled in by the same weight toward {@value #SKY_VIEW}
 * blocks (the sky's dome lies 16 blocks above the camera, so it goes over to the fog's colour as the fog closes), and once
 * the fog has closed in whole it is not drawn at all, the game's own way under blindness and darkness
 * ({@code LevelRenderer.doesMobEffectBlockSky}, {@link #hidesSky}): the sun, the moon, the stars and other mods' bodies with
 * it. Embeddium skips the chunks past a fog's end, so in a large cave the ceiling beyond the fog was left out and the sky
 * was drawn there, bright where the fog should be dark, and Chunks Fade In's fog colour taken from the sky behind the
 * terrain brightened the walls toward it. The clouds fade into the fog as a weather's do ({@code CloudShading}), covered
 * by it through the air ({@link #skyCover}).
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
    /** The sky's fog end once the fog has closed in whole, blocks (the sky's dome is 16 above the camera). */
    static final float SKY_VIEW = 8.0F;
    /** The weight past which the sky is not drawn at all. */
    private static final float SKY_HIDDEN = 0.999F;
    /**
     * How long the last terrain fog event's weight stands for the sky (it is drawn before the terrain's fog is set). Every
     * frame's terrain event sets it again, so this only ends it when no world is drawn; a slow frame keeps it.
     */
    private static final long SKY_WEIGHT_NANOS = 2_000_000_000L;
    /** How fast the depth term follows its target, per second, in each of its two stages (0.1.159). */
    private static final double EASE_PER_SECOND = 5.0;
    /** The longest step of time one fog event eases over, seconds (a stall doesn't jump the fog). */
    private static final double MAX_STEP_SECONDS = 0.1;
    /** The depth term the target is held under: above 1 there is no fog, so easing out never waits on height. */
    private static final float D_CAP = 1.25F;
    /** 0.1.158's way: only the sky light term eased, the height at once ({@code -Dcamafy.bedrockFogEase=false}). */
    private static final boolean EASED = !"false".equalsIgnoreCase(System.getProperty("camafy.bedrockFogEase"));
    /** How fast 0.1.158's sky light term followed, per second. */
    private static final double OLD_SKY_EASE_PER_SECOND = 4.0;

    private static ClientLevel easedLevel;
    private static float easedSky = Float.NaN, easedD1 = Float.NaN, easedD2 = Float.NaN, targetD = D_CAP;
    private static long easedAt;
    // this event's fog
    private static float d = 2.0F, weight, view;
    // the last terrain event's weight, for the next sky and clouds (0.1.151)
    private static volatile float skyWeight;
    private static volatile long skyWeightAt;

    private BedrockFog() {}

    /** Whether the bedrock fog closes in for this terrain fog event (works it out; {@link #apply} then sets it). */
    static boolean wanted(ViewportEvent.RenderFog event) {
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return false;
        weight = 0.0F;
        d = 2.0F;
        skyWeight = 0.0F;
        skyWeightAt = System.nanoTime();
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Camera camera = event.getCamera();
        if (level == null || camera == null || !applies(level)) {
            easedD1 = easedD2 = easedSky = Float.NaN;
            return false;
        }
        boolean on = CamafyClientConfig.bedrockFog() && !(camera.getEntity() instanceof Player p && (p.isCreative() || p.isSpectator()));
        if (!EASED && !on) return false;
        // the eye as it is drawn this frame (the camera's position is interpolated between ticks)
        Vec3 cam = camera.getPosition();
        float sky = level.getBrightness(LightLayer.SKY, BlockPos.containing(cam)) / 16.0F;
        float height = (float) ((cam.y - level.getMinBuildHeight() + 4.0) / 32.0);
        d = EASED ? eased(level, on ? Mth.clamp(sky + height, 0.0F, D_CAP) : D_CAP) : oldWay(level, sky, height);
        if (d >= 1.0F) return false;
        view = Math.max(MIN_VIEW, FULL_VIEW * Math.max(0.0F, d) * Math.max(0.0F, d));
        float t = Mth.clamp((1.0F - d) / COME_IN, 0.0F, 1.0F);
        weight = t * t * (3.0F - 2.0F * t);
        skyWeight = weight;
        return weight > 0.0F;
    }

    /**
     * The depth term following {@code target} through two smoothing stages in time (0.1.159): a step of the target comes
     * through with no jump, softly at both ends. A new level, or no fog event for two seconds, starts at the target.
     */
    private static float eased(ClientLevel level, float target) {
        targetD = target;
        long now = System.nanoTime();
        if (level != easedLevel || Float.isNaN(easedD2) || now - easedAt > 2_000_000_000L) {
            easedD1 = easedD2 = target;
        } else {
            double dt = Math.min(MAX_STEP_SECONDS, Math.max(0L, now - easedAt) / 1.0E9);
            float a = (float) (1.0 - Math.exp(-EASE_PER_SECOND * dt));
            easedD1 += (target - easedD1) * a;
            easedD2 += (easedD1 - easedD2) * a;
        }
        easedLevel = level;
        easedAt = now;
        return easedD2;
    }

    /** 0.1.158's depth term: the sky light eased, the height as it is. */
    private static float oldWay(ClientLevel level, float sky, float height) {
        long now = System.nanoTime();
        if (level != easedLevel || Float.isNaN(easedSky) || now - easedAt > 2_000_000_000L) {
            easedSky = sky;
        } else {
            easedSky += (float) ((sky - easedSky) * (1.0 - Math.exp(-OLD_SKY_EASE_PER_SECOND * (now - easedAt) / 1.0E9)));
        }
        easedLevel = level;
        easedAt = now;
        targetD = easedSky + height;
        return targetD;
    }

    /** Vanilla's own fog took over (a fluid, blindness, darkness): no bedrock fog this frame, and none for the sky. */
    static void stoodDown() {
        weight = 0.0F;
        d = 2.0F;
        skyWeight = 0.0F;
        skyWeightAt = System.nanoTime();
    }

    /** The bedrock fog's weight for the sky and the clouds: the last terrain fog event's, while it is fresh. */
    static float skyWeight() {
        if (System.nanoTime() - skyWeightAt > SKY_WEIGHT_NANOS) return 0.0F;
        return skyWeight;
    }

    /** Whether the bedrock fog fogs this sky fog event. */
    static boolean wantedSky(ViewportEvent.RenderFog event) {
        return event.getMode() == FogRenderer.FogMode.FOG_SKY && skyWeight() > 0.0F;
    }

    /** Pulls the sky's fog in by the bedrock fog's weight, toward {@link #SKY_VIEW}. */
    static void applySky(ViewportEvent.RenderFog event) {
        float w = skyWeight();
        if (w <= 0.0F) return;
        float baseFar = event.getFarPlaneDistance();
        float far = logLerp(w, baseFar, Math.min(baseFar, SKY_VIEW));
        if (!(far < baseFar)) return;
        event.setFarPlaneDistance(Math.max(1.0F, far));
        // from the fog's end where a mod has put the start past it (the fog switched off): see apply
        float nearFrom = EASED ? Math.min(event.getNearPlaneDistance(), far) : event.getNearPlaneDistance();
        event.setNearPlaneDistance(Mth.lerp(w, nearFrom, 0.0F));
    }

    /**
     * Whether the sky is left undrawn ({@code LevelRenderer.doesMobEffectBlockSky}, which answers for blindness and
     * darkness): the bedrock fog has closed in whole. Render thread.
     */
    public static boolean hidesSky() {
        return skyWeight() >= SKY_HIDDEN && CamafyClientConfig.bedrockFog();
    }

    /**
     * How much of the sky's sun, moon and stars the bedrock fog covers (0..1): its eased weight, read while the sky is drawn
     * as a floor of the rain level ({@code WeatherHooks.beginSky}), so they are faded out before the sky stops being drawn
     * at all ({@link #hidesSky}) and nothing pops (0.1.159). 0 with {@code -Dcamafy.bedrockFogEase=false}. Render thread.
     */
    public static float skyBodiesCover() {
        return EASED ? skyWeight() : 0.0F;
    }

    /** How much of the sky the bedrock fog covers for the clouds (0..1): its weight. */
    static float skyCover() {
        return skyWeight();
    }

    /** Closes the fog in for this event ({@link #wanted} said so), and tells {@link WeatherFog} for far renderers. */
    static void apply(ViewportEvent.RenderFog event) {
        if (weight <= 0.0F) return;
        float baseFar = event.getFarPlaneDistance(), baseNear = event.getNearPlaneDistance();
        float far = logLerp(weight, baseFar, Math.min(baseFar, view));
        if (!(far < baseFar)) return;
        // A pack mod can switch the game's fog off by putting its start past its end (Float.MAX_VALUE in the main pack):
        // blended from there the start stayed out at nine tenths of the end until the weight was whole, then jumped to a
        // third of the view in one frame (0.1.159). It is blended from the fog's end instead.
        float nearFrom = EASED ? Math.min(baseNear, far) : baseNear;
        float near = Math.min(Mth.lerp(weight, nearFrom, far * START), far * 0.9F);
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

    /** For the harness: "d x weight w view v sky s hidesSky b target t eased e". */
    public static String describe() {
        return String.format(Locale.ROOT, "d %.3f weight %.3f view %.1f sky %.3f hidesSky %b target %.3f eased %b",
                d, weight, view, EASED ? easedD2 : easedSky, hidesSky(), targetD, EASED);
    }
}
