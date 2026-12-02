package net.camacraft.camafy.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.screen.ScreenDef;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pictures a server's screen shows from a link (0.1.139): fetched once per link off the render thread (https only,
 * redirects only to https, at most {@link #MAX_BYTES} and {@link #MAX_SIDE} pixels a side, PNG or JPEG), kept on disk in
 * {@code camafy/cache/link-images} for {@code screens.linkImageCacheHours}, and drawn from a texture with mipmaps (a
 * large picture drawn small stays smooth). A link that fails is tried again after five minutes; a stale copy on disk
 * stands in when the link can't be reached. At most {@link #MAX_TEXTURES} pictures are held on the graphics card; the
 * longest unseen goes first. Everything here but the fetch runs on the render thread.
 *
 * @since 0.1.139
 */
public final class LinkImages {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    public static final int MAX_SIDE = 1024;
    static final int MAX_TEXTURES = 64;
    private static final long RETRY_MS = 5 * 60_000L;
    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_LEVELS = 5;

    enum State { LOADING, READY, FAILED }

    static final class Entry {
        final String url;
        final String hash;
        volatile State state = State.LOADING;
        @Nullable
        ResourceLocation texture;
        int width, height;
        long usedAt, failedAt;
        String why = "";

        Entry(String url) {
            this.url = url;
            this.hash = hash(url);
        }
    }

    /** By link, the least recently drawn first (render thread only). */
    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>(16, 0.75f, true);
    /** For tests: links fetched, read from disk, failed; textures released. */
    static volatile int fetched, fromDisk, failed, released;

    private LinkImages() {}

    /**
     * The picture of a link, its load started the first time it is asked for (and again five minutes after a
     * failure); null when link pictures are off on this client or the link may not be fetched.
     */
    @Nullable
    static Entry get(String url) {
        if (!ScreenClientConfig.linkImages() || !ScreenDef.imageLink(url)) return null;
        long now = Util.getMillis();
        Entry e = ENTRIES.get(url);
        if (e == null || e.state == State.FAILED && now - e.failedAt > RETRY_MS) {
            if (e == null) {
                e = new Entry(url);
                ENTRIES.put(url, e);
            }
            e.state = State.LOADING;
            Entry loading = e;
            Util.ioPool().execute(() -> load(loading));
        }
        e.usedAt = now;
        return e;
    }

    /** What each link's picture is doing, for tests: {@code url -> state width height why}. */
    static Map<String, String> snapshot() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Entry e : ENTRIES.values()) out.put(e.url, e.state + " " + e.width + " " + e.height + (e.why.isEmpty() ? "" : " " + e.why));
        out.put("fetched", String.valueOf(fetched));
        out.put("fromDisk", String.valueOf(fromDisk));
        out.put("failed", String.valueOf(failed));
        out.put("released", String.valueOf(released));
        return out;
    }

    // ------------------------------------------------------------------ loading (off the render thread)

    private static void load(Entry e) {
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("camafy").resolve("cache").resolve("link-images");
            Path file = dir.resolve(e.hash + ".png");
            long maxAge = ScreenClientConfig.cacheHours() * 3_600_000L;
            NativeImage image = null;
            boolean disk = false;
            if (Files.isRegularFile(file) && System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() < maxAge) {
                image = readCached(file);
                disk = image != null;
            }
            if (image == null) {
                try {
                    image = decode(fetch(e.url));
                } catch (IOException ex) {
                    NativeImage stale = Files.isRegularFile(file) ? readCached(file) : null;
                    if (stale == null) throw ex;
                    image = stale;
                    disk = true;
                }
                if (!disk) {
                    try {   // kept for next time; a copy that can't be written only costs a fetch later
                        Files.createDirectories(dir);
                        Path tmp = dir.resolve(e.hash + ".tmp");
                        image.writeToFile(tmp);
                        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } catch (IOException | RuntimeException ex) {
                        Camafy.LOGGER.debug("[Camafy] a screen's picture from {} could not be kept on disk: {}", e.url, ex.toString());
                    }
                }
            }
            if (disk) fromDisk++;
            else fetched++;
            NativeImage[] levels = levels(image);
            Minecraft.getInstance().execute(() -> upload(e, levels));
        } catch (Exception ex) {
            String why = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            Minecraft.getInstance().execute(() -> {
                failed++;
                e.state = State.FAILED;
                e.failedAt = Util.getMillis();
                e.why = why;
            });
            Camafy.LOGGER.debug("[Camafy] a screen's picture from {} could not be shown: {}", e.url, why);
        }
    }

    @Nullable
    private static NativeImage readCached(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            if (image.getWidth() < 1 || image.getHeight() < 1 || image.getWidth() > MAX_SIDE || image.getHeight() > MAX_SIDE) {
                image.close();
                return null;
            }
            return image;
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }

    private static byte[] fetch(String link) throws IOException {
        URL url;
        try {
            url = new URI(link).toURL();
        } catch (Exception ex) {
            throw new IOException("not a link");
        }
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "Camafy screen pictures");
            c.setRequestProperty("Accept", "image/png, image/jpeg");
            try {
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String to = c.getHeaderField("Location");
                    if (to == null) throw new IOException("a redirect without a place");
                    URL next = new URL(url, to);
                    if (!ScreenDef.imageLink(next.toString())) throw new IOException("redirected to a link that is not https");
                    url = next;
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code);
                long length = c.getContentLengthLong();
                if (length > MAX_BYTES) throw new IOException("over " + MAX_BYTES + " bytes");
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream(length > 0 ? (int) length : 16384);
                    byte[] buf = new byte[16384];
                    int total = 0, n;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > MAX_BYTES) throw new IOException("over " + MAX_BYTES + " bytes");
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                }
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("more than " + MAX_REDIRECTS + " redirects");
    }

    /** A PNG or a JPEG, its size checked from its header before it is decoded. */
    static NativeImage decode(byte[] b) throws IOException {
        if (b.length > 24 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            int w = int32(b, 16), h = int32(b, 20);
            checkSize(w, h);
            NativeImage image = NativeImage.read(b);
            if (image.getWidth() != w || image.getHeight() != h) {
                image.close();
                throw new IOException("a PNG whose size is not its header's");
            }
            return image;
        }
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
                if (!readers.hasNext()) throw new IOException("no JPEG reader");
                ImageReader reader = readers.next();
                try {
                    reader.setInput(in, true, true);
                    int w = reader.getWidth(0), h = reader.getHeight(0);
                    checkSize(w, h);
                    BufferedImage read = reader.read(0);
                    NativeImage image = new NativeImage(w, h, false);
                    for (int y = 0; y < h; y++) {
                        for (int x = 0; x < w; x++) {
                            int argb = read.getRGB(x, y);
                            // the game's images hold ABGR
                            image.setPixelRGBA(x, y, (argb & 0xFF00FF00) | (argb & 0xFF) << 16 | (argb >> 16) & 0xFF);
                        }
                    }
                    return image;
                } finally {
                    reader.dispose();
                }
            }
        }
        throw new IOException("not a PNG or JPEG picture");
    }

    private static void checkSize(int w, int h) throws IOException {
        if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) throw new IOException(w + "x" + h + " pixels, over " + MAX_SIDE + " a side");
    }

    private static int int32(byte[] b, int at) {
        return (b[at] & 0xFF) << 24 | (b[at + 1] & 0xFF) << 16 | (b[at + 2] & 0xFF) << 8 | b[at + 3] & 0xFF;
    }

    /** The picture and its smaller copies, each half the last (colours weighted by their alpha), down to 1 pixel or 5 levels. */
    static NativeImage[] levels(NativeImage base) {
        List<NativeImage> out = new ArrayList<>();
        out.add(base);
        NativeImage last = base;
        while (out.size() < MAX_LEVELS && last.getWidth() > 1 && last.getHeight() > 1) {
            int w = last.getWidth() / 2, h = last.getHeight() / 2;
            NativeImage next = new NativeImage(w, h, false);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int a = 0, r = 0, g = 0, bl = 0;
                    for (int dy = 0; dy < 2; dy++) {
                        for (int dx = 0; dx < 2; dx++) {
                            int p = last.getPixelRGBA(Math.min(last.getWidth() - 1, x * 2 + dx), Math.min(last.getHeight() - 1, y * 2 + dy));
                            int pa = p >>> 24;
                            a += pa;
                            r += (p & 0xFF) * pa;
                            g += (p >> 8 & 0xFF) * pa;
                            bl += (p >> 16 & 0xFF) * pa;
                        }
                    }
                    int pixel = a == 0 ? 0 : (a / 4) << 24 | (bl / a) << 16 | (g / a) << 8 | (r / a);
                    next.setPixelRGBA(x, y, pixel);
                }
            }
            out.add(next);
            last = next;
        }
        return out.toArray(new NativeImage[0]);
    }

    // ------------------------------------------------------------------ on the render thread

    private static void upload(Entry e, NativeImage[] levels) {
        RenderSystem.assertOnRenderThread();
        if (ENTRIES.get(e.url) != e) {   // let go of meanwhile
            for (NativeImage l : levels) l.close();
            return;
        }
        ResourceLocation id = new ResourceLocation(Camafy.MODID, "link_image/" + e.hash);
        Minecraft.getInstance().getTextureManager().register(id, new LinkTexture(levels));
        e.texture = id;
        e.width = levels[0].getWidth();
        e.height = levels[0].getHeight();
        e.state = State.READY;
        trim();
    }

    /** Releases the longest-unseen pictures over {@link #MAX_TEXTURES} that nobody drew in the last ten seconds. */
    private static void trim() {
        int ready = 0;
        for (Entry e : ENTRIES.values()) if (e.state == State.READY) ready++;
        if (ready <= MAX_TEXTURES) return;
        long now = Util.getMillis();
        Iterator<Entry> it = ENTRIES.values().iterator();
        while (ready > MAX_TEXTURES && it.hasNext()) {
            Entry e = it.next();
            if (e.state != State.READY || now - e.usedAt < 10_000L) continue;
            Minecraft.getInstance().getTextureManager().release(e.texture);
            released++;
            it.remove();
            ready--;
        }
    }

    private static String hash(String url) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(url.hashCode());
        }
    }

    /** A picture with its smaller copies on the graphics card, filtered smoothly. */
    private static final class LinkTexture extends AbstractTexture {
        @Nullable
        private NativeImage[] levels;

        LinkTexture(NativeImage[] levels) {
            this.levels = levels;
        }

        @Override
        public void load(ResourceManager resources) {
            NativeImage[] l = levels;
            if (l == null) return;   // already on the card (a resource reload keeps it)
            levels = null;
            TextureUtil.prepareImage(getId(), l.length - 1, l[0].getWidth(), l[0].getHeight());
            for (int i = 0; i < l.length; i++) l[i].upload(i, 0, 0, 0, 0, l[i].getWidth(), l[i].getHeight(), true, true, l.length > 1, true);
        }
    }
}
