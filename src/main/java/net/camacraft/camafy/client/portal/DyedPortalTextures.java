package net.camacraft.camafy.client.portal;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.Camafy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.MetadataSectionSerializer;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraftforge.event.AddPackFindersEvent;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The textures of dyed nether portals: for each of the sixteen dyes a copy of the game's own animated portal texture
 * ({@code minecraft:block/nether_portal}, every frame and its animation) in that dye's colours,
 * {@code camafy:block/dyed_nether_portal/<dye>}. Made on each client at every resource reload, from the texture in the
 * game's jar, and served by a hidden built-in pack (as {@code client.texture.Recolours} serves its textures), so the pack
 * ships no picture and the block atlas takes them like any other block texture.
 *
 * <p>Why a copy and not a tint: the purple texture has next to no green (0 to 92 of 255, 11 on average), and a vertex
 * colour only multiplies it, so a tint can only darken it toward red or blue: white, yellow, lime, green, cyan and light
 * blue all came out dark purple, blue or brown. The copy takes each pixel's place between the texture's darkest and
 * brightest (its swirl) and puts it between the dye darkened and the dye lightened toward white, the texture's average
 * at the dye itself; the alpha stays the game's.
 *
 * @since 0.1.128
 */
public final class DyedPortalTextures {
    private static final ResourceLocation SOURCE = new ResourceLocation("minecraft", "textures/block/nether_portal.png");
    private static final ResourceLocation SOURCE_META = new ResourceLocation("minecraft", "textures/block/nether_portal.png.mcmeta");
    /** How far the darkest pixel goes below the dye, and the brightest toward white. */
    private static final float DARKEN = 0.55F, LIGHTEN = 0.45F;
    private static final ResourceLocation[] SPRITES = new ResourceLocation[16];
    private static final float[][] PARTICLES = new float[16][];

    static {
        for (DyeColor dye : DyeColor.values()) {
            SPRITES[dye.getId()] = Camafy.id("block/dyed_nether_portal/" + dye.getName());
            float[] d = dye.getTextureDiffuseColors();
            // the game's portal particle is a lighter purple than its texture: halfway from the dye to its lightest
            PARTICLES[dye.getId()] = new float[] {mix(d[0], lighten(d[0]), 0.5F), mix(d[1], lighten(d[1]), 0.5F), mix(d[2], lighten(d[2]), 0.5F)};
        }
    }

    /** What the last reload made, for the log and tests. */
    public static volatile int lastCount;
    public static volatile long lastMillis;

    private DyedPortalTextures() {}

    /** The sprite name of a dye's portal texture. */
    public static ResourceLocation spriteName(int dye) {
        return SPRITES[dye];
    }

    /** A dye's portal texture in the block atlas, or null when it was not made (the atlas answers its missing sprite). */
    static TextureAtlasSprite sprite(int dye) {
        TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager().getAtlas(InventoryMenu.BLOCK_ATLAS).getSprite(SPRITES[dye]);
        return sprite.contents().name().equals(SPRITES[dye]) ? sprite : null;
    }

    /** The colour of a dyed portal's particles (red, green, blue, 0 to 1), for a dye id 0 to 15. */
    public static float[] particleColour(int dye) {
        return PARTICLES[dye];
    }

    static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        // hidden: always on and not listed among the packs a player sorts (as each mod's own resources are)
        Pack.Info info = new Pack.Info(Component.literal("Dyed nether portal textures"), 15, 15, FeatureFlagSet.of(), true);
        Pack pack = Pack.create("builtin/camafy_dyed_portals", Component.literal("Camafy: dyed portals"), true,
                Resources::new, info, PackType.CLIENT_RESOURCES, Pack.Position.BOTTOM, false, PackSource.BUILT_IN);
        event.addRepositorySource(consumer -> consumer.accept(pack));
    }

    /** Every texture and its animation, as files of the pack. */
    static Map<ResourceLocation, byte[]> make() {
        long start = System.nanoTime();
        Map<ResourceLocation, byte[]> files = new LinkedHashMap<>();
        try {
            IoSupplier<InputStream> png = Minecraft.getInstance().getVanillaPackResources().getResource(PackType.CLIENT_RESOURCES, SOURCE);
            if (png == null) {
                Camafy.LOGGER.warn("[Camafy] dyed portals: the game's portal texture is missing, portals stay purple");
                return files;
            }
            IoSupplier<InputStream> meta = Minecraft.getInstance().getVanillaPackResources().getResource(PackType.CLIENT_RESOURCES, SOURCE_META);
            byte[] animation;
            if (meta != null) {
                try (InputStream in = meta.get()) {
                    animation = in.readAllBytes();
                }
            } else {
                animation = "{\"animation\":{}}".getBytes(StandardCharsets.UTF_8);
            }
            int w, h;
            int[] argb;
            try (InputStream in = png.get(); NativeImage image = NativeImage.read(in)) {
                w = image.getWidth();
                h = image.getHeight();
                argb = new int[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) argb[y * w + x] = fromAbgr(image.getPixelRGBA(x, y));
                }
            }
            for (DyeColor dye : DyeColor.values()) {
                int[] out = recolour(argb, dye.getTextureDiffuseColors());
                ResourceLocation name = SPRITES[dye.getId()];
                ResourceLocation file = new ResourceLocation(name.getNamespace(), "textures/" + name.getPath() + ".png");
                files.put(file, png(out, w, h));
                files.put(new ResourceLocation(file.getNamespace(), file.getPath() + ".mcmeta"), animation);
            }
        } catch (IOException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] dyed portals: the textures could not be made, portals stay purple", e);
            files.clear();
        }
        lastCount = files.size() / 2;
        lastMillis = (System.nanoTime() - start) / 1_000_000L;
        Camafy.LOGGER.info("[Camafy] dyed portals: made {} portal textures in {} ms", lastCount, lastMillis);
        return files;
    }

    /**
     * The picture in a dye's colours: each pixel's place between the darkest and the brightest of the picture (by a
     * weighted sum leaning on red and blue, where the purple texture's swirl is) put between the dye darkened and the dye
     * lightened toward white, the average place at the dye itself. Alpha as it was. Pure: no game state.
     */
    public static int[] recolour(int[] argb, float[] dye) {
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        double sum = 0;
        int n = 0;
        float[] lum = new float[argb.length];
        for (int i = 0; i < argb.length; i++) {
            int p = argb[i];
            lum[i] = 0.5F * ((p >> 16) & 255) + 0.15F * ((p >> 8) & 255) + 0.35F * (p & 255);
            if ((p >>> 24) == 0) continue;
            lo = Math.min(lo, lum[i]);
            hi = Math.max(hi, lum[i]);
            sum += lum[i];
            n++;
        }
        int[] out = new int[argb.length];
        if (n == 0) return out;
        float span = Math.max(1e-3F, hi - lo);
        float mean = (float) ((sum / n - lo) / span);
        mean = Math.max(0.05F, Math.min(0.95F, mean));
        for (int i = 0; i < argb.length; i++) {
            float t = Math.max(0F, Math.min(1F, (lum[i] - lo) / span));
            int rgb = 0;
            for (int c = 0; c < 3; c++) {
                float d = dye[c];
                float v = t <= mean ? mix(d * DARKEN, d, t / mean) : mix(d, lighten(d), (t - mean) / (1F - mean));
                rgb = (rgb << 8) | Math.round(Math.max(0F, Math.min(1F, v)) * 255F);
            }
            out[i] = (argb[i] & 0xFF000000) | rgb;
        }
        return out;
    }

    private static float lighten(float c) {
        return c + (1F - c) * LIGHTEN;
    }

    private static float mix(float a, float b, float k) {
        return a + (b - a) * k;
    }

    private static byte[] png(int[] argb, int w, int h) throws IOException {
        try (NativeImage image = new NativeImage(NativeImage.Format.RGBA, w, h, false)) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) image.setPixelRGBA(x, y, toAbgr(argb[y * w + x]));
            }
            return image.asByteArray();
        }
    }

    /** NativeImage keeps a pixel as 0xAABBGGRR. */
    private static int fromAbgr(int abgr) {
        return (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
    }

    private static int toAbgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
    }

    /**
     * The textures as a resource pack. The game opens its packs anew at every resource reload, so each opening makes
     * them once, from the game's texture, the first time the game asks this pack for anything.
     */
    private static final class Resources implements PackResources {
        private final String id;
        private volatile Map<ResourceLocation, byte[]> files;

        Resources(String id) {
            this.id = id;
        }

        private Map<ResourceLocation, byte[]> files() {
            Map<ResourceLocation, byte[]> f = files;
            if (f == null) {
                synchronized (this) {
                    f = files;
                    if (f == null) files = f = make();
                }
            }
            return f;
        }

        @Override
        public IoSupplier<InputStream> getRootResource(String... path) {
            return null;
        }

        @Override
        public IoSupplier<InputStream> getResource(PackType type, ResourceLocation location) {
            if (type != PackType.CLIENT_RESOURCES || !Camafy.MODID.equals(location.getNamespace())) return null;
            byte[] bytes = files().get(location);
            return bytes == null ? null : () -> new ByteArrayInputStream(bytes);
        }

        @Override
        public void listResources(PackType type, String namespace, String path, ResourceOutput output) {
            if (type != PackType.CLIENT_RESOURCES || !Camafy.MODID.equals(namespace)) return;
            String prefix = path.endsWith("/") ? path : path + "/";
            if (!"textures/block/dyed_nether_portal/".startsWith(prefix) && !prefix.startsWith("textures/block/dyed_nether_portal/")) return;
            for (Map.Entry<ResourceLocation, byte[]> e : files().entrySet()) {
                if (!e.getKey().getPath().startsWith(prefix)) continue;
                byte[] bytes = e.getValue();
                output.accept(e.getKey(), () -> new ByteArrayInputStream(bytes));
            }
        }

        @Override
        public Set<String> getNamespaces(PackType type) {
            Set<String> namespaces = new HashSet<>();
            if (type == PackType.CLIENT_RESOURCES) namespaces.add(Camafy.MODID);
            return namespaces;
        }

        @Override
        public <T> T getMetadataSection(MetadataSectionSerializer<T> serializer) {
            return null;
        }

        @Override
        public String packId() {
            return id;
        }

        @Override
        public boolean isBuiltin() {
            return true;
        }

        @Override
        public void close() {
            // byte arrays only, gone with this pack when the next reload opens a new one
        }
    }
}
