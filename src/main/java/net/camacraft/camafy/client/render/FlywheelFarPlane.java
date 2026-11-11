package net.camacraft.camafy.client.render;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flywheel and a far plane at infinity (0.1.87).
 *
 * <p>VS Genesis gives the game no far plane, so that its planets and stars are not cut off:
 * {@code GameRenderer.getDepthFar} answers infinity, and the projection built from it reaches as far as there is anything.
 * Flywheel 1.0.6 draws translucent geometry in a pass of its own (order-independent transparency) that works each
 * fragment's distance back from its depth with the near and the far distance: with the far one infinite that is infinity
 * over infinity. Every fragment of the pass came out as nothing, so the translucent blocks of a Create contraption
 * (stained glass, ice, slime, honey) were not drawn at all, while the solid and cut-out ones were.
 *
 * <p>The working back is done right instead: as Flywheel's shader sources are read, the one place that asks for the
 * distance ({@code linear_depth()} in {@code flywheel:internal/common.frag}, whichever pack it comes from) is given a
 * function that knows a projection without a far plane, where the distance is the near plane over what the depth leaves of
 * 1, and hands a finite far plane on to Flywheel's own as before. The game's projection is not touched, so Genesis' sky is
 * drawn as it was. A source without that place is left as it is (a Flywheel that changed it, or fixed it).
 *
 * <p>Telling Flywheel a finite far distance in place of infinity (the first form of this, by answering
 * {@code getDepthFar} to it alone) drew the glass with thin streaks: the depths come from a projection without a far
 * plane, and working them back as if it had one, however far, did not fit the pass.
 *
 * <p>Found with the pack harness' {@code create_glass} by leaving mods out: gone without VS Genesis, gone with Flywheel
 * 1.0.5 (which has no such pass), and the game's far distance read as infinity. Switch:
 * {@code -Dcamafy.flywheelFarPlane=false}. Only with Flywheel 1.0.x ({@code CamafyMixinPlugin}).
 */
public final class FlywheelFarPlane {
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("camafy.flywheelFarPlane"));
    private static final String NAMESPACE = "flywheel";
    /** The call that works a fragment's distance back from its depth, as Flywheel 1.0.6 writes it. */
    private static final Pattern CALL = Pattern.compile("linearize_depth\\s*\\(\\s*gl_FragCoord\\.z\\s*,\\s*_flw_cullData\\.znear\\s*,\\s*_flw_cullData\\.zfar\\s*\\)");
    /** The function that call stands in: ours goes before it. */
    private static final Pattern HOME = Pattern.compile("float\\s+linear_depth\\s*\\(\\s*\\)");
    private static final String HELPER = """
            // Camafy (FlywheelFarPlane): a fragment's distance from its depth, also for a projection without a far plane (VS
            // Genesis'), where it is the near plane over what the depth leaves of 1
            float camafy_linear_depth(float depth, float znear, float zfar) {
                if (!(zfar > znear) || zfar > 1.0e7) return znear / max(1.0 - depth, 1.0e-9);
                return linearize_depth(depth, znear, zfar);
            }

            """;
    private static final AtomicInteger PATCHED = new AtomicInteger();

    private FlywheelFarPlane() {}

    /** Whether a resource is one of Flywheel's shader sources that may hold the place. */
    public static boolean concerns(ResourceLocation location) {
        return ENABLED && NAMESPACE.equals(location.getNamespace()) && location.getPath().endsWith(".frag");
    }

    /** A source read through this gives its text with the place repaired, or as it is when it has no such place. */
    public static Resource repaired(Resource original) {
        return new Resource(original.source(), () -> {
            byte[] bytes;
            try (InputStream in = original.open()) {
                bytes = in.readAllBytes();
            }
            String text = new String(bytes, StandardCharsets.UTF_8);
            String out = repair(text);
            return new ByteArrayInputStream(out == text ? bytes : out.getBytes(StandardCharsets.UTF_8));
        }, original::metadata);
    }

    /** The listing of a folder with Flywheel's fragment sources in it read through {@link #repaired}; the same map without any. */
    public static Map<ResourceLocation, Resource> repaired(Map<ResourceLocation, Resource> found) {
        boolean any = false;
        for (ResourceLocation location : found.keySet()) {
            if (concerns(location)) {
                any = true;
                break;
            }
        }
        if (!any) return found;
        Map<ResourceLocation, Resource> out = new TreeMap<>(found);
        out.replaceAll((location, resource) -> concerns(location) ? repaired(resource) : resource);
        return out;
    }

    /** A shader source with the place repaired; the same string when it has none or is repaired already. */
    public static String repair(String source) {
        if (source.contains("camafy_linear_depth")) return source;
        Matcher call = CALL.matcher(source);
        if (!call.find()) return source;
        Matcher home = HOME.matcher(source);
        if (!home.find() || home.start() > call.start()) return source;
        String out = source.substring(0, home.start()) + HELPER + source.substring(home.start(), call.start())
                + "camafy_linear_depth(gl_FragCoord.z, _flw_cullData.znear, _flw_cullData.zfar)" + source.substring(call.end());
        if (PATCHED.getAndIncrement() == 0) {
            LOGGER.info("[Camafy] Flywheel's translucent pass works a distance back from a depth without a far plane too (VS Genesis has none)");
        }
        return out;
    }

    /** For tests: how many shader sources were repaired as they were read. */
    public static int repairedSources() {
        return PATCHED.get();
    }
}
