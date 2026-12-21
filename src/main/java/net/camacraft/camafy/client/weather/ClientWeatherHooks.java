package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.gui.hud.HudOverlays;
import net.camacraft.camafy.util.log.LogOnce;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.weather.AmbientMix;
import net.camacraft.camafy.weather.Shelter;
import net.camacraft.camafy.weather.impl.CellSyncPacket;
import net.camacraft.camafy.weather.impl.LevelWeatherSlot;
import net.camacraft.camafy.weather.impl.WeatherEffects;
import net.camacraft.camafy.weather.impl.WeatherHooks;
import net.minecraft.util.Mth;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The client side of local weather: keeps each client level's cells, sets the camera as the
 * default weather context, and calls the registered {@link WeatherRenderer}s from Camafy's client
 * mixins and Forge's render events. Render thread only.
 */
public final class ClientWeatherHooks {
    private static final Map<ResourceLocation, WeatherView> VIEWS = new HashMap<>();
    private static final Map<WeatherView, WeatherRenderer> RENDERER_OF = new HashMap<>();
    private static final List<WeatherView> ACTIVE = new ArrayList<>();
    private static final Map<ResourceLocation, WeatherSoundLoop> SOUNDS = new HashMap<>();
    private static final LocalPrecipitation PRECIPITATION = new LocalPrecipitation();
    private static final Comparator<WeatherView> BY_PRIORITY = Comparator.comparingInt(v -> v.cells.get(0).profile().priority());

    private static long frame, viewsKey = Long.MIN_VALUE;
    private static int ticks;
    private static boolean cameraExposed = true;
    /**
     * {@code tickRain} off the render thread: AsyncParticles' "Async Weather Tick" wraps the whole
     * method and runs it on its own worker, Camafy's hook at its head included. The views and cells
     * are render-thread state (iterating them there while the render thread rebuilt them was a
     * ConcurrentModificationException, in AsyncParticles' worker and in {@code skyBrightness}), so an
     * off-thread call only answers whether vanilla's splashes are cancelled, and the precipitation
     * tick itself runs on the render thread at the end of the client tick.
     */
    private static volatile int offThreadTickRainAt = Integer.MIN_VALUE;
    private static volatile boolean vanillaRainTickCancelled;
    private static int precipitationTickedAt = Integer.MIN_VALUE;

    private ClientWeatherHooks() {}

    /** Called once from Camafy's client setup. */
    public static void init(IEventBus forgeBus, IEventBus modBus) {
        WeatherHooks.clientCamera = ClientWeatherHooks::cameraPosition;
        WeatherHooks.clientRenderThread = () -> Minecraft.getInstance().isSameThread();
        CellSyncPacket.clientHandler = ClientWeatherHooks::onPacket;
        forgeBus.addListener(ClientWeatherHooks::onLevelLoad);
        forgeBus.addListener(ClientWeatherHooks::onLevelUnload);
        forgeBus.addListener(ClientWeatherHooks::onClientTick);
        forgeBus.addListener(ClientWeatherHooks::onRenderTick);
        forgeBus.addListener(ClientWeatherHooks::onFogColor);
        forgeBus.addListener(ClientWeatherHooks::onFog);
        forgeBus.addListener(ClientWeatherHooks::onRenderStage);
        forgeBus.addListener(BoltColours::onEntityJoin);
        modBus.addListener(CloudShading::registerShaders);
        modBus.addListener((RegisterGuiOverlaysEvent event) ->
                HudOverlays.above(event, VanillaGuiOverlay.VIGNETTE, "weather", (gui, graphics, partialTick, width, height) ->
                        renderOverlays(graphics, partialTick, width, height)));
    }

    static int ticks() {
        return ticks;
    }

    static void renderersChanged() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && WeatherHooks.source(mc.level) instanceof ClientWeatherState state) {
            mc.execute(state::refreshRenderers);
        }
    }

    // ---- state ----------------------------------------------------------------------------------

    static @Nullable ClientWeatherState state() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return null;
        return WeatherHooks.source(level) instanceof ClientWeatherState s ? s : attach(level);
    }

    private static ClientWeatherState attach(ClientLevel level) {
        ClientWeatherState state = new ClientWeatherState(level);
        WeatherHooks.slot(level).source = state;
        return state;
    }

    private static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ClientLevel level && !(WeatherHooks.source(level) instanceof ClientWeatherState)) attach(level);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ClientLevel level)) return;
        LevelWeatherSlot slot = WeatherHooks.slot(level);
        slot.source = null;
        slot.clearContext();
        for (WeatherSoundLoop loop : SOUNDS.values()) loop.end();
        SOUNDS.clear();
    }

    private static void onPacket(CellSyncPacket packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !level.dimension().location().equals(packet.dimension())) return;
        ClientWeatherState state = state();
        if (state != null) state.apply(packet);
    }

    private static @Nullable Vec3 cameraPosition(Level level) {
        Minecraft mc = Minecraft.getInstance();
        if (level != mc.level) return null;
        Camera camera = mc.gameRenderer.getMainCamera();
        if (camera.isInitialized()) return camera.getPosition();
        Entity e = mc.getCameraEntity();
        return e == null ? null : e.position();
    }

    // ---- views ------------------------------------------------------------------------------------

    /**
     * The types near the camera, ascending priority; recomputed once per frame (or tick). Render
     * thread only: from any other thread (a mod running vanilla's sky or weather code on a worker)
     * there are none, as the shared lists here are rebuilt on the render thread.
     */
    private static List<WeatherView> views(float partialTick, @Nullable Camera camera) {
        if (!Minecraft.getInstance().isSameThread()) return List.of();
        long key = camera == null ? -1L - ticks : frame;
        if (key == viewsKey) return ACTIVE;
        viewsKey = key;
        for (WeatherView v : ACTIVE) v.cells.clear();
        ACTIVE.clear();
        RENDERER_OF.clear();
        ClientWeatherState state = state();
        if (state == null || state.cells.isEmpty()) return ACTIVE;
        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = camera != null && camera.isInitialized() ? camera.getPosition()
                : mc.getCameraEntity() != null ? mc.getCameraEntity().getEyePosition() : null;
        if (cam == null) return ACTIVE;
        for (ClientCell c : state.cells) {
            WeatherRenderer r = c.renderer;
            if (r == null) continue;
            double dx = cam.x - c.x(partialTick), dz = cam.z - c.z(partialTick);
            double edge = Math.sqrt(dx * dx + dz * dz) - c.radius();
            if (edge > r.range()) continue;
            WeatherView v = VIEWS.computeIfAbsent(c.typeId, WeatherView::new);
            if (v.cells.isEmpty()) {
                ACTIVE.add(v);
                RENDERER_OF.put(v, r);
                v.type = c.type();
                v.level = state.level;
                v.camera = camera;
                v.cameraPos = cam;
                v.partialTick = partialTick;
                v.intensity = 0;
                v.precipitation = 0;
                v.ambience = 0;
                v.nearestEdge = Double.POSITIVE_INFINITY;
                v.exposed = cameraExposed;
            }
            v.cells.add(c);
            v.intensity = Math.max(v.intensity, c.intensityAt(cam.x, cam.y, cam.z, partialTick));
            v.precipitation = Math.max(v.precipitation, c.precipitationIntensityAt(cam.x, cam.y, cam.z, partialTick));
            v.ambience = Math.max(v.ambience, c.ambienceIntensityAt(cam.x, cam.y, cam.z, partialTick));
            v.nearestEdge = Math.min(v.nearestEdge, edge);
        }
        for (WeatherView v : ACTIVE) {
            if (v.cells.size() > 1) v.cells.sort(Comparator.comparingDouble(c -> -c.insideBy(cam.x, cam.z)));
        }
        if (ACTIVE.size() > 1) ACTIVE.sort(BY_PRIORITY);
        return ACTIVE;
    }

    private static Camera mainCamera() {
        return Minecraft.getInstance().gameRenderer.getMainCamera();
    }

    static float intensityAtCamera(ResourceLocation typeId) {
        for (WeatherView v : views(Minecraft.getInstance().getFrameTime(), mainCamera())) {
            if (v.typeId.equals(typeId)) return v.intensity;
        }
        return 0.0F;
    }

    /** Calls {@code hook} for each view (at the camera: only those the camera is inside), catching and logging failures once per type. */
    private static void each(List<WeatherView> views, boolean insideOnly, String hookName, ViewHook hook) {
        for (int i = 0; i < views.size(); i++) {
            WeatherView v = views.get(i);
            if (insideOnly && v.intensity <= 0.0F) continue;
            WeatherRenderer r = RENDERER_OF.get(v);
            if (r == null) continue;
            try {
                hook.call(r, v);
            } catch (RuntimeException e) {
                LogOnce.error(Camafy.LOGGER, "weather-renderer:" + v.typeId + ":" + hookName,
                        "Weather renderer for {} failed in {}; only this is logged once", v.typeId, hookName, e);
            }
        }
    }

    @FunctionalInterface
    private interface ViewHook {
        void call(WeatherRenderer renderer, WeatherView view);
    }

    // ---- mixin entry points -------------------------------------------------------------------------

    public static Vec3 skyColor(ClientLevel level, Vec3 color, float partialTick) {
        if (level != Minecraft.getInstance().level) return color;
        Vec3[] out = {color};
        each(views(partialTick, mainCamera()), true, "skyColor", (r, v) -> out[0] = r.skyColor(v, out[0]));
        return BoltColours.tintSky(level, out[0], partialTick);
    }

    /** Whether the cloud colour being computed is the background's (storm clouds shade each cell's own). */
    private static boolean cloudColorBypassed;

    /** {@code getCloudColor}'s head: the darkening context, and the background's alone while clouds are shaded per cell. */
    public static void cloudColorStart(ClientLevel level) {
        WeatherHooks.beginDarkening(level);
        if (!Minecraft.getInstance().isSameThread()) return;
        cloudColorBypassed = level == Minecraft.getInstance().level && CloudShading.colorsPerCell();
        if (cloudColorBypassed) WeatherHooks.slot(level).bypassDepth++;
    }

    /** {@code getCloudColor}'s return. */
    public static Vec3 cloudColorEnd(ClientLevel level, Vec3 color, float partialTick) {
        WeatherHooks.endDarkening(level);
        if (cloudColorBypassed && Minecraft.getInstance().isSameThread()) {
            cloudColorBypassed = false;
            LevelWeatherSlot slot = WeatherHooks.slot(level);
            if (slot.bypassDepth > 0) slot.bypassDepth--;
            return color;
        }
        return cloudColor(level, color, partialTick);
    }

    public static Vec3 cloudColor(ClientLevel level, Vec3 color, float partialTick) {
        if (level != Minecraft.getInstance().level) return color;
        Vec3[] out = {color};
        each(views(partialTick, mainCamera()), true, "cloudColor", (r, v) -> out[0] = r.cloudColor(v, out[0]));
        return out[0];
    }

    public static float skyBrightness(ClientLevel level, float brightness, float partialTick) {
        if (level != Minecraft.getInstance().level) return brightness;
        float[] out = {brightness};
        each(views(partialTick, mainCamera()), true, "skyBrightness", (r, v) -> out[0] = r.skyBrightness(v, out[0]));
        return out[0];
    }

    /**
     * Inside {@code renderSnowAndRain}, just before vanilla reads its rain level (after the dimension's
     * own weather renderer declined, and after Oculus/Iris switched to its weather phase): the types'
     * own precipitation, then vanilla's rain and snow per position when a cell is near, in which case
     * vanilla's single-level sheet is told the rain level is 0 and draws nothing. Nothing is cancelled,
     * so every other mod's hooks in the method (Oculus's end of the weather phase) still run.
     */
    public static void renderPrecipitation(LightTexture light, float partialTick, double camX, double camY, double camZ) {
        ClientWeatherState state = state();
        if (state == null || state.cells.isEmpty()) return;
        List<WeatherView> views = views(partialTick, mainCamera());
        for (WeatherView v : views) v.lightTexture = light;
        try {
            each(views, false, "renderPrecipitation", WeatherRenderer::renderPrecipitation);
        } finally {
            for (WeatherView v : views) v.lightTexture = null;
        }
        if (!PRECIPITATION.active(state, camX, camZ)) return;
        PRECIPITATION.render(state, light, partialTick, camX, camY, camZ, ticks);
        WeatherHooks.slot(state.level).suppressRainOnce = true;
    }

    /**
     * Start of {@code tickRain}. True cancels vanilla's splashes and rain sounds. Off the render
     * thread (AsyncParticles) it only answers from the render thread's last tick and leaves the work
     * to {@link #onClientTick}.
     */
    public static boolean tickPrecipitation(Camera camera) {
        if (!Minecraft.getInstance().isSameThread()) {
            offThreadTickRainAt = ticks;
            return vanillaRainTickCancelled;
        }
        return precipitationTick(camera);
    }

    /** The precipitation tick, once per client tick, on the render thread. */
    private static boolean precipitationTick(Camera camera) {
        precipitationTickedAt = ticks;
        boolean cancel = false;
        ClientWeatherState state = state();
        if (state != null && !state.cells.isEmpty()) {
            each(views(1.0F, null), false, "tickPrecipitation", WeatherRenderer::tickPrecipitation);
            Vec3 cam = camera.getPosition();
            if (PRECIPITATION.active(state, cam.x, cam.z)) {
                PRECIPITATION.tick(state, camera, ticks);
                cancel = true;
            }
        }
        vanillaRainTickCancelled = cancel;
        return cancel;
    }

    // ---- events -----------------------------------------------------------------------------------

    private static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        frame++;
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            LevelWeatherSlot slot = WeatherHooks.slot(level);
            slot.darkDepth = 0;
            slot.suppressRainOnce = false;
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        // tickRain went to another thread lately (AsyncParticles): its precipitation tick is done here
        if (ticks - offThreadTickRainAt <= 2 && precipitationTickedAt != ticks && mainCamera().isInitialized()) {
            precipitationTick(mainCamera());
        }
        ticks++;
        ClientWeatherState state = state();
        if (state == null) return;
        state.tick();
        ParticleRainLocalRain.clientTick(mc.level);
        Entity camEntity = mc.getCameraEntity();
        if (camEntity != null && ticks % 5 == 0) cameraExposed = Shelter.isExposed(camEntity);
        if (state.cells.isEmpty()) {
            fadeOutSounds();
            return;
        }
        WeatherEffects.windPush(mc.level, state.cells, true);
        each(views(1.0F, null), false, "clientTick", WeatherRenderer::clientTick);
        updateSounds(state, camEntity);
    }

    /**
     * The loops: one per type, at the type's strongest cell's loudness around the camera; and never
     * louder together than the budget ({@link CamafyClientConfig#weatherLoopBudget}): when the loops
     * around you would add up past it, each is scaled down by the same share (the thunderstorm in
     * its rain, with hail inside it, is no louder than one storm). Thunder and the like are not loops
     * and keep their own volume.
     */
    private static void updateSounds(ClientWeatherState state, @Nullable Entity camEntity) {
        Map<ResourceLocation, Float> targets = new HashMap<>();
        Map<ResourceLocation, AmbientSound> loops = new HashMap<>();
        if (camEntity != null) {
            Vec3 cam = camEntity.getEyePosition();
            for (ClientCell c : state.cells) {
                AmbientSound sound = c.renderer == null ? null : c.renderer.ambientSound();
                if (sound == null) continue;
                loops.putIfAbsent(c.typeId, sound);
                float inside = c.intensityAt(cam.x, cam.y, cam.z);
                float t;
                if (inside > 0.0F) {
                    t = inside;
                } else {
                    double edge = -c.insideBy(cam.x, cam.z);
                    t = edge < sound.hearingRange() && sound.hearingRange() > 0
                            ? (float) (c.peakIntensity() * 0.5 * (1.0 - edge / sound.hearingRange())) : 0.0F;
                }
                if (!cameraExposed) t *= 0.5F;
                targets.merge(c.typeId, t, Math::max);
            }
            double total = 0.0;
            for (Map.Entry<ResourceLocation, Float> e : targets.entrySet()) {
                AmbientSound sound = loops.get(e.getKey());
                if (sound != null) total += e.getValue() * sound.volume();
            }
            float scale = AmbientMix.budgetScale(total, CamafyClientConfig.weatherLoopBudget());
            if (scale < 1.0F) targets.replaceAll((k, v) -> v * scale);
        }
        Minecraft mc = Minecraft.getInstance();
        for (Map.Entry<ResourceLocation, Float> e : targets.entrySet()) {
            WeatherSoundLoop loop = SOUNDS.get(e.getKey());
            if (e.getValue() > 0.01F && (loop == null || loop.isStopped())) {
                AmbientSound sound = loops.get(e.getKey());
                if (sound == null) continue;
                loop = new WeatherSoundLoop(sound);
                SOUNDS.put(e.getKey(), loop);
                mc.getSoundManager().play(loop);
            }
            if (loop != null) loop.setTarget(e.getValue());
        }
        for (Iterator<Map.Entry<ResourceLocation, WeatherSoundLoop>> it = SOUNDS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<ResourceLocation, WeatherSoundLoop> e = it.next();
            if (!targets.containsKey(e.getKey())) e.getValue().setTarget(0.0F);
            if (e.getValue().isStopped()) it.remove();
        }
    }

    private static void fadeOutSounds() {
        for (Iterator<WeatherSoundLoop> it = SOUNDS.values().iterator(); it.hasNext(); ) {
            WeatherSoundLoop loop = it.next();
            loop.setTarget(0.0F);
            if (loop.isStopped()) it.remove();
        }
    }

    private static void onFogColor(ViewportEvent.ComputeFogColor event) {
        if (vanillaFogTakesOver(event.getCamera(), event.getCamera().getFluidInCamera())) return;
        List<WeatherView> views = views((float) event.getPartialTick(), event.getCamera());
        if (views.isEmpty()) return;
        float r0 = event.getRed(), g0 = event.getGreen(), b0 = event.getBlue();
        each(views, true, "fogColor", (r, v) -> r.fogColor(v, event));
        float back = leavingFluid();
        if (back > 0.0F) {
            event.setRed(Mth.lerp(back, event.getRed(), r0));
            event.setGreen(Mth.lerp(back, event.getGreen(), g0));
            event.setBlue(Mth.lerp(back, event.getBlue(), b0));
        }
    }

    private static void onFog(ViewportEvent.RenderFog event) {
        if (vanillaFogTakesOver(event.getCamera(), event.getType())) {
            // no weather fog: Distant Horizons keeps its own (fully thick under water), vanilla's stays vanilla's
            if (event.getMode() == FogRenderer.FogMode.FOG_TERRAIN) BedrockFog.stoodDown();
            WeatherFog.afterEvent(event, false);
            return;
        }
        List<WeatherView> views = views((float) event.getPartialTick(), event.getCamera());
        // the bedrock fog (patch bedrock_fog) belongs to the place, not a weather, but goes the same way to Distant Horizons;
        // the sky closes in with it (0.1.151)
        boolean bedrock = BedrockFog.wanted(event);
        boolean bedrockSky = BedrockFog.wantedSky(event);
        if (views.isEmpty() && !bedrock && !bedrockSky) {
            WeatherFog.afterEvent(event, false);
            return;
        }
        float near = event.getNearPlaneDistance(), far = event.getFarPlaneDistance();
        var shape = event.getFogShape();
        WeatherFog.beginEvent();
        if (bedrock) BedrockFog.apply(event);
        if (bedrockSky) BedrockFog.applySky(event);
        if (!views.isEmpty()) each(views, true, "fog", (r, v) -> r.fog(v, event));
        float back = leavingFluid();
        if (back > 0.0F) {
            // just out of the water: the weather's fog comes in over a moment, not in one frame (a swimmer's eye at the surface
            // goes in and out of the water, and each way was a jump between the water's fog and the whole weather fog)
            event.setFarPlaneDistance(Mth.lerp(back, event.getFarPlaneDistance(), far));
            event.setNearPlaneDistance(Mth.lerp(back, event.getNearPlaneDistance(), near));
        }
        boolean changed = near != event.getNearPlaneDistance() || far != event.getFarPlaneDistance() || shape != event.getFogShape();
        if (changed) {
            // Forge applies RenderFog's changes only when the event is cancelled.
            event.setCanceled(true);
            // the clouds fade into the fog the weather pulled in (render.cloudsInWeatherFog)
            if (event.getMode() == FogRenderer.FogMode.FOG_TERRAIN) CloudShading.weatherFog(event.getNearPlaneDistance(), event.getFarPlaneDistance(), far);
        }
        // for Distant Horizons, which sets fog after this event (render.weatherFogWithDistantHorizons)
        WeatherFog.afterEvent(event, changed, near, far);
    }

    /**
     * Whether vanilla's own fog takes over from the sky's (render.weatherFogYieldsToVanillaFog, 0.1.64): the camera in a
     * fluid or powder snow ({@code type}, from {@code Camera.getFluidInCamera}, which Camafy answers once a frame), a
     * modded fluid at the camera's block, or its entity blinded or in darkness (vanilla's mob-effect fog): the states
     * Distant Horizons 3.3 calls special and fogs fully ({@code isFogStateSpecial}, mirrored by
     * {@code client.render.DhLodNearClip.hiddenNow}, which then draws no LOD at all). A weather's fog and tint belong to the open air: under
     * water a storm pulling the fog in thinned Distant Horizons' underwater fog to 1 - weight and the LODs showed through
     * the water (the owner, 2026-10-30, with a dry lightning cell overhead: "I can see distant horizon LODs through water
     * when I go underwater. They appear transparent").
     */
    static boolean vanillaFogTakesOver(net.minecraft.client.Camera camera, net.minecraft.world.level.material.FogType type) {
        if (!CamafyClientConfig.weatherFogYieldsToVanillaFog()) return false;
        if (type != null && type != net.minecraft.world.level.material.FogType.NONE) {
            lastInFluidNanos = System.nanoTime();
            return true;
        }
        if (camera == null) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            net.minecraft.world.level.material.Fluid fluid = mc.level.getFluidState(camera.getBlockPosition()).getType();
            // as DH compares it (by id: flowing water counts as special too)
            if (fluid != net.minecraft.world.level.material.Fluids.EMPTY && fluid != net.minecraft.world.level.material.Fluids.WATER
                    && fluid != net.minecraft.world.level.material.Fluids.LAVA) return true;
        }
        return camera.getEntity() instanceof net.minecraft.world.entity.LivingEntity living
                && (living.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS) || living.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS));
    }

    /** When the camera was last in a fluid or powder snow (the weather fog stood down), nanoTime; 0 never. */
    private static long lastInFluidNanos;
    /** Seconds the weather's fog takes to come back after the camera leaves a fluid. */
    private static final double LEAVE_FLUID_SECONDS = 0.6;

    /**
     * How much of vanilla's fog still shows in the weather's after the camera has just left a fluid: 1 right after, easing to
     * 0 over {@value #LEAVE_FLUID_SECONDS} seconds (0 when it has not been in one).
     */
    private static float leavingFluid() {
        if (lastInFluidNanos == 0L) return 0.0F;
        double t = (System.nanoTime() - lastInFluidNanos) / 1.0E9 / LEAVE_FLUID_SECONDS;
        if (t >= 1.0 || t < 0.0) return 0.0F;
        float x = (float) (1.0 - t);
        return x * x * (3.0F - 2.0F * x);
    }

    private static void onRenderStage(RenderLevelStageEvent event) {
        List<WeatherView> views = views(event.getPartialTick(), event.getCamera());
        if (views.isEmpty()) return;
        each(views, false, "renderLevelStage", (r, v) -> r.renderLevelStage(v, event));
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && !ShaderPacks.inUse()) {
            each(views, true, "renderPostEffect", WeatherRenderer::renderPostEffect);
            Minecraft.getInstance().getMainRenderTarget().bindWrite(false);
        }
    }

    private static void renderOverlays(GuiGraphics graphics, float partialTick, int width, int height) {
        List<WeatherView> views = views(partialTick, mainCamera());
        if (views.isEmpty()) return;
        each(views, true, "renderOverlay", (r, v) -> r.renderOverlay(v, graphics, partialTick, width, height));
    }
}
