package net.camacraft.camafy.client.texture;

import com.mojang.blaze3d.platform.NativeImage;
import net.camacraft.camafy.client.texture.Recolouring.Picture;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.language.IModFileInfo;
import net.minecraftforge.forgespi.locating.IModFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Reads a texture as its own mod ships it, from that mod's jar (or the game's own for {@code minecraft:}), by its
 * name as models write it ({@code moonsweaponry:item/diamond_katana} is
 * {@code assets/moonsweaponry/textures/item/diamond_katana.png}). Resource packs that replace it are not consulted:
 * the recolours start from the mods' own art. One reader serves one reload; it remembers what it read.
 */
final class TextureFiles {
    private final Map<ResourceLocation, Optional<Picture>> read = new HashMap<>();
    private final Map<String, Optional<IModFile>> owners = new HashMap<>();

    /** The texture's pixels, or empty when no mod (or the game) has it. */
    Optional<Picture> picture(ResourceLocation texture) {
        return read.computeIfAbsent(texture, this::load);
    }

    private Optional<Picture> load(ResourceLocation texture) {
        ResourceLocation file = new ResourceLocation(texture.getNamespace(), "textures/" + texture.getPath() + ".png");
        try (InputStream in = open(file)) {
            if (in == null) return Optional.empty();
            try (NativeImage image = NativeImage.read(in)) {
                int w = image.getWidth();
                int h = image.getHeight();
                int[] pixels = new int[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) pixels[y * w + x] = fromAbgr(image.getPixelRGBA(x, y));
                }
                return Optional.of(new Picture(w, h, pixels));
            }
        } catch (IOException | RuntimeException e) {
            Recolours.warnOnce("could not read " + file + ": " + e);
            return Optional.empty();
        }
    }

    private InputStream open(ResourceLocation file) throws IOException {
        if ("minecraft".equals(file.getNamespace())) {
            IoSupplier<InputStream> s = Minecraft.getInstance().getVanillaPackResources().getResource(PackType.CLIENT_RESOURCES, file);
            if (s != null) return s.get();
        }
        String path = "assets/" + file.getNamespace() + "/" + file.getPath();
        Optional<IModFile> owner = owners.computeIfAbsent(file.getNamespace() + "|" + path, k -> owner(file.getNamespace(), path));
        if (owner.isEmpty()) return null;
        return Files.newInputStream(owner.get().findResource(path));
    }

    /** The mod file that holds the path: the mod of that id first, else any mod's jar that has it. */
    private static Optional<IModFile> owner(String namespace, String path) {
        IModFileInfo named = ModList.get().getModFileById(namespace);
        if (named != null && Files.isRegularFile(named.getFile().findResource(path))) return Optional.of(named.getFile());
        for (IModFileInfo info : ModList.get().getModFiles()) {
            Path p = info.getFile().findResource(path);
            if (Files.isRegularFile(p)) return Optional.of(info.getFile());
        }
        return Optional.empty();
    }

    /** The PNG of a picture. */
    static byte[] png(Picture picture) throws IOException {
        try (NativeImage image = new NativeImage(NativeImage.Format.RGBA, picture.width, picture.height, false)) {
            for (int y = 0; y < picture.height; y++) {
                for (int x = 0; x < picture.width; x++) image.setPixelRGBA(x, y, toAbgr(picture.pixels[y * picture.width + x]));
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
}
