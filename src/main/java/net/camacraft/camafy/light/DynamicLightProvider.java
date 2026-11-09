package net.camacraft.camafy.light;

import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * A mod's dynamic lights, asked for every tick by whichever side shows the light (the client that draws it, the server that
 * places light blocks for players without the client mod; in {@code hybrid} both). Give each light with a stable key, at
 * its position for the moment asked ({@code partialTick} is 1 on a tick, else the moment of the frame being drawn), and
 * only lights that are on: a light not given this tick fades out. Keep it cheap: it runs once a tick and, for the
 * shaders, once a frame. Register with {@link DynamicLights#register}.
 *
 * @since 0.1.84
 */
@FunctionalInterface
public interface DynamicLightProvider {
    void collect(Level level, float partialTick, Consumer<LightSource> out);
}
