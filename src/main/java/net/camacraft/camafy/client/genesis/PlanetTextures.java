package net.camacraft.camafy.client.genesis;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.client.CamafyClientConfig;
import net.camacraft.camafy.compat.genesis.CelestialSettings;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A picture for every VS Genesis planet ({@code genesis.planetTextureFallback} in camafy-client.toml). Genesis draws a
 * planet with {@code genesis:textures/planets/<namespace>/<path>.png} of its body's id, and a world made while the server
 * ran (Multiworld's, a planet through Camafy's {@code genesis.runtimeWorldPlanets}) has none: the missing-texture
 * checkerboard. Such a planet is drawn with Earth's picture, or the moon's when its atmosphere doesn't use Earth's colours
 * (read from the body Genesis synced to this client); a picture a resource pack adds for it wins. Decided once per body
 * and session. Since 0.1.46.
 *
 * <p>Since 0.1.50 a body may have a look of its own ({@link CelestialSettings}: {@code /planet set <body> tint|look}): the
 * picture it is drawn with (Earth's or the moon's, or its own) tinted, kept as a texture of this client's
 * ({@code camafy:textures/planets/tinted/<namespace>/<path>.png}, made from the picture when first drawn and again when the
 * setting changes). The tint takes the picture's brightness in the tint's colour, mixed 70/30 with the picture, so
 * Earth's seas and land still show under it and the moon's grey takes it whole.</p>
 */
public final class PlanetTextures {
    private static final ResourceLocation EARTH = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
    private static final ResourceLocation MOON = ResourceLocation.fromNamespaceAndPath("genesis", "moon");
    private static final ResourceKey<Registry<Object>> CELESTIALS = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("genesis", "celestials"));
    private static final Map<ResourceLocation, ResourceLocation> CHOSEN = new ConcurrentHashMap<>();
    /** How much of a tinted picture is the tint (the rest is the picture itself). */
    private static final float TINT_SHARE = 0.7F;
    private static final Map<ResourceLocation, Tinted> TINTED = new ConcurrentHashMap<>();

    /** One body's tinted picture: the texture this client registered for it and what it was made from. */
    private static final class Tinted {
        final ResourceLocation location;
        DynamicTexture texture;
        int revision = Integer.MIN_VALUE;
        int tint = -1;
        ResourceLocation picture;

        Tinted(ResourceLocation location) {
            this.location = location;
        }
    }

    private PlanetTextures() {}

    public static void init(IEventBus forge) {
        forge.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> CHOSEN.clear());
        forge.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            CHOSEN.clear();
            // the textures stay registered (the render types Genesis made for them hold their locations); a new world
            // remakes their pixels from its own settings
            TINTED.values().forEach(t -> t.revision = Integer.MIN_VALUE);
        });
    }

    /** The body whose picture Genesis should draw for {@code body}: itself when it has one. */
    public static ResourceLocation pictureFor(ResourceLocation body) {
        if (body == null) return body;
        String look = CelestialSettings.of(body).look();
        if ("earth".equals(look)) return EARTH;
        if ("moon".equals(look)) return MOON;
        if (!CamafyClientConfig.genesisPlanetTextureFallback()) return body;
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
        int tint = CelestialSettings.of(body).tint();
        if (tint >= 0 && tint != 0xFFFFFF) {
            ResourceLocation tinted = tinted(body, picture, tint);
            if (tinted != null) return tinted;
        }
        if (picture.equals(body)) return texture;
        return ResourceLocation.fromNamespaceAndPath("genesis", "planets/" + picture.getNamespace() + "/" + picture.getPath());
    }

    /**
     * {@code camafy:planets/tinted/<ns>/<path>} for the body, its texture (re)made when its setting changed; null when the
     * picture can't be read (the untinted picture is drawn then). On the render thread, where Genesis draws.
     */
    private static ResourceLocation tinted(ResourceLocation body, ResourceLocation picture, int tint) {
        Tinted t = TINTED.computeIfAbsent(body, b -> new Tinted(Camafy.id("planets/tinted/" + b.getNamespace() + "/" + b.getPath())));
        int revision = CelestialSettings.revision();
        if (t.texture != null && t.revision == revision) return t.location;
        if (t.texture != null && t.tint == tint && picture.equals(t.picture)) {
            t.revision = revision;
            return t.location;
        }
        Minecraft mc = Minecraft.getInstance();
        ResourceLocation file = ResourceLocation.fromNamespaceAndPath("genesis", "textures/planets/" + picture.getNamespace() + "/" + picture.getPath() + ".png");
        Optional<Resource> resource = mc.getResourceManager().getResource(file);
        if (resource.isEmpty()) return null;
        try (InputStream in = resource.get().open(); NativeImage base = NativeImage.read(in)) {
            NativeImage pixels = t.texture == null ? null : t.texture.getPixels();
            boolean reuse = pixels != null && pixels.getWidth() == base.getWidth() && pixels.getHeight() == base.getHeight();
            NativeImage image = reuse ? pixels : new NativeImage(base.getWidth(), base.getHeight(), false);
            tint(base, image, tint);
            if (reuse) {
                t.texture.upload();
            } else {
                t.texture = new DynamicTexture(image);
                // the location is ours (camafy:textures/...): the render type Genesis makes for it binds this texture
                mc.getTextureManager().register(textureFile(t.location), t.texture);
            }
            t.tint = tint;
            t.picture = picture;
            t.revision = revision;
            return t.location;
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] couldn't tint {}'s picture {}", body, file, e);
            return null;
        }
    }

    /** {@code ns:planets/...} as Genesis turns it into a texture file: {@code ns:textures/planets/....png}. */
    private static ResourceLocation textureFile(ResourceLocation location) {
        return ResourceLocation.fromNamespaceAndPath(location.getNamespace(), "textures/" + location.getPath() + ".png");
    }

    /** {@code base} into {@code out}: its brightness in the tint's colour, mixed with itself. NativeImage pixels are ABGR. */
    static void tint(NativeImage base, NativeImage out, int rgb) {
        float tr = ((rgb >> 16) & 0xFF) / 255F, tg = ((rgb >> 8) & 0xFF) / 255F, tb = (rgb & 0xFF) / 255F;
        // the tint's own brightness, so a dark tint doesn't darken the picture and a light one doesn't wash it out
        float tl = Math.max(0.05F, 0.299F * tr + 0.587F * tg + 0.114F * tb);
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int abgr = base.getPixelRGBA(x, y);
                int a = (abgr >>> 24) & 0xFF, b = (abgr >> 16) & 0xFF, g = (abgr >> 8) & 0xFF, r = abgr & 0xFF;
                float l = (0.299F * r + 0.587F * g + 0.114F * b) / tl;
                int nr = mix(r, l * tr), ng = mix(g, l * tg), nb = mix(b, l * tb);
                out.setPixelRGBA(x, y, (a << 24) | (nb << 16) | (ng << 8) | nr);
            }
        }
    }

    private static int mix(int own, float tinted) {
        return Math.max(0, Math.min(255, Math.round(own * (1 - TINT_SHARE) + tinted * TINT_SHARE)));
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
