package net.camacraft.camafy.client.texture;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The colour work of {@link Recolours}, on plain pixels ({@code 0xAARRGGBB}): which colours of a picture are its
 * material, what a material's shades are, and the picture with one material's shades put in place of another's.
 *
 * <p>The material's colours are found by comparing the same picture in two materials (a diamond katana beside an
 * iron one): a colour that stands where the other picture has another colour is the material's, unless the same
 * colour also stands where the two agree (a handle's wood, a gem, the outline both share). Each material colour is
 * then given the shade of the target material at the same place of the brightness order, so the picture keeps its
 * shading, its outline and every part that isn't the material.</p>
 */
final class Recolouring {
    /** A pixel counts when it is at least this opaque. */
    private static final int SOLID = 128;
    /** A palette of more colours than this is noisy (a gem drawn with a gradient): it is summed up in bands. */
    private static final int MANY_COLOURS = 24;
    /** How many shades a noisy palette is summed up in. */
    private static final int BANDS = 8;
    /** A colour of a palette that covers less than this share of its pixels is a fleck, not a shade. */
    private static final double FLECK = 0.03;
    /** The fewest shades a palette keeps, flecks or not. */
    private static final int FEWEST = 4;

    private Recolouring() {}

    static int rgb(int argb) {
        return argb & 0xFFFFFF;
    }

    static int alpha(int argb) {
        return argb >>> 24;
    }

    static double luminance(int rgb) {
        return 0.299 * ((rgb >> 16) & 255) + 0.587 * ((rgb >> 8) & 255) + 0.114 * (rgb & 255);
    }

    private static final Comparator<Integer> BY_LUMINANCE = Comparator.<Integer>comparingDouble(Recolouring::luminance).thenComparingInt(c -> c);

    /**
     * The material's colours from pairs of the same picture in the material and in another: the colours of the first
     * where the second differs, less those that also stand where the two agree. Pairs of different sizes are passed by.
     */
    static Set<Integer> materialColours(Collection<Picture[]> pairs) {
        Set<Integer> changed = new LinkedHashSet<>();
        Set<Integer> shared = new HashSet<>();
        for (Picture[] pair : pairs) {
            Picture a = pair[0];
            Picture b = pair[1];
            if (a.width != b.width || a.height != b.height) continue;
            for (int i = 0; i < a.pixels.length; i++) {
                int p = a.pixels[i];
                if (alpha(p) < SOLID) continue;
                int q = b.pixels[i];
                if (alpha(q) < SOLID || rgb(q) != rgb(p)) changed.add(rgb(p));
                else shared.add(rgb(p));
            }
        }
        changed.removeAll(shared);
        return changed;
    }

    /**
     * A material's shades, darkest first, from its own pictures (an ingot, a gem, its sword): their solid colours less
     * the excluded ones (a handle's wood). A palette of few colours keeps the colours that cover at least 3% of the
     * pixels; a noisy one is summed up as eight bands of equal pixel counts by brightness, each band's mean colour.
     */
    static List<Integer> palette(Collection<Picture> pictures, Set<Integer> exclude) {
        Map<Integer, Integer> counts = new HashMap<>();
        List<Integer> pixels = new ArrayList<>();
        for (Picture picture : pictures) {
            for (int p : picture.pixels) {
                if (alpha(p) < SOLID) continue;
                int c = rgb(p);
                if (exclude.contains(c)) continue;
                counts.merge(c, 1, Integer::sum);
                pixels.add(c);
            }
        }
        if (pixels.isEmpty()) return List.of();
        List<Integer> shades = new ArrayList<>();
        if (counts.size() > MANY_COLOURS) {
            pixels.sort(BY_LUMINANCE);
            int n = pixels.size();
            for (int band = 0; band < BANDS; band++) {
                int from = band * n / BANDS;
                int to = Math.max(from + 1, (band + 1) * n / BANDS);
                long r = 0, g = 0, b = 0;
                for (int i = from; i < to && i < n; i++) {
                    int c = pixels.get(i);
                    r += (c >> 16) & 255;
                    g += (c >> 8) & 255;
                    b += c & 255;
                }
                int k = Math.max(1, Math.min(to, n) - from);
                int mean = (int) (r / k) << 16 | (int) (g / k) << 8 | (int) (b / k);
                if (!shades.contains(mean)) shades.add(mean);
            }
        } else {
            int total = pixels.size();
            List<Integer> common = new ArrayList<>(counts.keySet());
            common.sort(Comparator.<Integer>comparingInt(counts::get).reversed().thenComparingInt(c -> c));
            for (int c : common) if (counts.get(c) >= FLECK * total) shades.add(c);
            if (shades.size() < FEWEST) {
                shades.clear();
                shades.addAll(common.subList(0, Math.min(FEWEST, common.size())));
            }
        }
        shades.sort(BY_LUMINANCE);
        return shades;
    }

    /** Each material colour, darkest first, to the palette's shade at the same place of the order. */
    static Map<Integer, Integer> mapping(Set<Integer> material, List<Integer> palette) {
        List<Integer> from = new ArrayList<>(material);
        from.sort(BY_LUMINANCE);
        Map<Integer, Integer> map = new HashMap<>();
        if (from.isEmpty() || palette.isEmpty()) return map;
        int n = from.size();
        int k = palette.size();
        for (int i = 0; i < n; i++) {
            int at = n == 1 ? (k - 1) / 2 : (int) Math.round(i * (k - 1) / (double) (n - 1));
            map.put(from.get(i), palette.get(at));
        }
        return map;
    }

    /** The picture with every material colour replaced, its alpha kept; everything else as it was. */
    static Picture apply(Picture source, Map<Integer, Integer> map) {
        int[] out = source.pixels.clone();
        for (int i = 0; i < out.length; i++) {
            int p = out[i];
            if (alpha(p) == 0) continue;
            Integer to = map.get(rgb(p));
            if (to != null) out[i] = (p & 0xFF000000) | to;
        }
        return new Picture(source.width, source.height, out);
    }

    /** A picture's size and pixels ({@code 0xAARRGGBB}, rows top to bottom). */
    static final class Picture {
        final int width;
        final int height;
        final int[] pixels;

        Picture(int width, int height, int[] pixels) {
            this.width = width;
            this.height = height;
            this.pixels = pixels;
        }
    }
}
