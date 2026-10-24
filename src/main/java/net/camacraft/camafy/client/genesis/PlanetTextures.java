package net.camacraft.camafy.client.genesis;

import net.camacraft.camafy.client.CamafyClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A picture for every VS Genesis planet ({@code genesis.planetTextureFallback} in camafy-client.toml). Genesis draws a
 * planet with {@code genesis:textures/planets/<namespace>/<path>.png} of its body's id, and a world made while the server
 * ran (Multiworld's, a planet through Camafy's {@code genesis.runtimeWorldPlanets}) has none: the missing-texture
 * checkerboard. Such a planet is drawn with Earth's picture, or the moon's when its atmosphere doesn't use Earth's colours
 * (read from the body Genesis synced to this client); a picture a resource pack adds for it wins. Decided once per body
 * and session. Since 0.1.46.
 */
public final class PlanetTextures {
    private static final ResourceLocation EARTH = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
    private static final ResourceLocation MOON = ResourceLocation.fromNamespaceAndPath("genesis", "moon");
    private static final ResourceKey<Registry<Object>> CELESTIALS = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("genesis", "celestials"));
    private static final Map<ResourceLocation, ResourceLocation> CHOSEN = new ConcurrentHashMap<>();

    private PlanetTextures() {}

    public static void init(IEventBus forge) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> CHOSEN.clear());
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> CHOSEN.clear());
    }

    /** The body whose picture Genesis should draw for {@code body}: itself when it has one. */
    public static ResourceLocation pictureFor(ResourceLocation body) {
        if (body == null || !CamafyClientConfig.genesisPlanetTextureFallback()) return body;
        return CHOSEN.computeIfAbsent(body, PlanetTextures::choose);
    }

    /**
     * The picture Genesis' planet renderer should bind for its texture location {@code genesis:planets/<ns>/<path>}
     * of a body: the same location when the body has a picture, else Earth's or the moon's (since 0.1.49; the body
     * id was swapped before).
     */
    public static ResourceLocation textureFor(ResourceLocation texture) {
        if (texture == null || !"genesis".equals(texture.getNamespace()) || !texture.getPath().startsWith("planets/")) return texture;
        String rest = texture.getPath().substring("planets/".length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) return texture;
        ResourceLocation body = ResourceLocation.tryBuild(rest.substring(0, slash), rest.substring(slash + 1));
        if (body == null) return texture;
        ResourceLocation picture = pictureFor(body);
        if (picture.equals(body)) return texture;
        return ResourceLocation.fromNamespaceAndPath("genesis", "planets/" + picture.getNamespace() + "/" + picture.getPath());
    }

    private static ResourceLocation choose(ResourceLocation body) {
        Minecraft mc = Minecraft.getInstance();
        ResourceLocation own = ResourceLocation.fromNamespaceAndPath("genesis", "textures/planets/" + body.getNamespace() + "/" + body.getPath() + ".png");
        if (mc.getResourceManager().getResource(own).isPresent()) return body;
        return earthLike(body) ? EARTH : MOON;
    }

    /** Whether the body's atmosphere uses Earth's colours ({@code genesis:overworld}), read reflectively from Genesis' record. */
    private static boolean earthLike(ResourceLocation body) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return true;
            Object celestial = mc.level.registryAccess().registry(CELESTIALS).map(r -> r.get(body)).orElse(null);
            if (celestial == null) return true;
            Object properties = celestial.getClass().getMethod("properties").invoke(celestial);
            Object atmosphere = properties.getClass().getMethod("atmosphere").invoke(properties);
            Object color = atmosphere.getClass().getMethod("color").invoke(atmosphere);
            return color != null && color.getClass().getName().endsWith("$Overworld");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }
}
