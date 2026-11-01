package net.camacraft.camafy.client.weather;

import net.camacraft.camafy.weather.WeatherCell;
import net.camacraft.camafy.weather.WeatherType;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What a {@link WeatherRenderer} hook sees: one weather type around the camera this frame (or
 * tick). Camafy reuses the object between calls; don't keep it.
 */
public final class WeatherView {
    final ResourceLocation typeId;
    @Nullable WeatherType type;
    ClientLevel level;
    @Nullable Camera camera;
    Vec3 cameraPos = Vec3.ZERO;
    float partialTick;
    float intensity;
    /** The strongest precipitation and ambience intensities of the type's cells at the camera (0.1.60). */
    float precipitation, ambience;
    double nearestEdge;
    boolean exposed;
    @Nullable LightTexture lightTexture;
    final List<WeatherCell> cells = new ArrayList<>();
    private final List<WeatherCell> cellsView = Collections.unmodifiableList(cells);

    WeatherView(ResourceLocation typeId) {
        this.typeId = typeId;
    }

    public ResourceLocation typeId() { return typeId; }

    /** The type, if registered on this client (a server-only weather mod's types aren't). */
    public @Nullable WeatherType type() { return type; }

    public ClientLevel level() { return level; }

    /** The camera; null in {@link WeatherRenderer#clientTick}. */
    public @Nullable Camera camera() { return camera; }

    public Vec3 cameraPos() { return cameraPos; }

    public float partialTick() { return partialTick; }

    /** The strongest intensity of the type's cells at the camera, 0 to 1 (0 while outside them all). */
    public float intensity() { return intensity; }

    /** The strongest intensity of what falls from the type's cells at the camera (0 under an overcast cell). @since 0.1.60 */
    public float precipitation() { return precipitation; }

    /** The strongest ambience intensity (darkening, cover) of the type's cells at the camera. @since 0.1.60 */
    public float ambience() { return ambience; }

    /**
     * Blocks from the camera to the nearest cell's edge: negative inside (how deep), positive
     * outside (how far). For weather heard or seen from a distance.
     */
    public double nearestEdge() { return nearestEdge; }

    /** Whether the camera is out under the sky ({@code weather.Shelter}), updated each tick. */
    public boolean exposed() { return exposed; }

    /** The type's cells within the renderer's range, nearest edge first. */
    public List<WeatherCell> cells() { return cellsView; }

    /** Vanilla's light texture, during {@link WeatherRenderer#renderPrecipitation} only. */
    public @Nullable LightTexture lightTexture() { return lightTexture; }

    /** The particles video setting: spawn half as many on DECREASED, none (or one) on MINIMAL, as vanilla's rain does. */
    public ParticleStatus particles() {
        return Minecraft.getInstance().options.particles().get();
    }

    /** Whether an Oculus/Iris shader pack is in use (see {@link ShaderPacks}). */
    public boolean shaderPackActive() {
        return ShaderPacks.inUse();
    }

    /** The strongest intensity of the type's cells at a point (interpolated to this frame). */
    public float intensityAt(double x, double y, double z) {
        float best = 0;
        for (WeatherCell c : cells) best = Math.max(best, c.intensityAt(x, y, z, partialTick));
        return best;
    }

    /**
     * The strongest intensity of what falls from the type's cells at a point (0 under an overcast cell; the plain
     * intensity for a type with no precipitation floor). For the precipitation drawn and its splashes and sounds.
     *
     * @since 0.1.60
     */
    public float precipitationAt(double x, double y, double z) {
        float best = 0;
        for (WeatherCell c : cells) best = Math.max(best, c.precipitationIntensityAt(x, y, z, partialTick));
        return best;
    }
}
