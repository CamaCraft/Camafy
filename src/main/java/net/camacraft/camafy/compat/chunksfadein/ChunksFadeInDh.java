package net.camacraft.camafy.compat.chunksfadein;

import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.slf4j.LoggerFactory;

/**
 * What Camafy does about Chunks Fade In's Distant Horizons support against Distant Horizons 3.3 (0.1.59, a temporary
 * patch until Chunks Fade In ships a 1.20 build for DH 3.3; upstream fixed it only for MC 26.3, in 3.0.29).
 *
 * <p>Chunks Fade In 3.0.25 for 1.20 (the last for 1.20) was built against DH 3.2. Against DH 3.3 two things in it break,
 * and nothing else: every DH class, field and method it names resolves in DH 3.3.3, and its terrain shader patches
 * compile there (checked with the NVIDIA driver on DH 3.3.3's own shader files):</p>
 * <ul>
 *   <li>{@code IrisGlDhMetaRendererMixin_forge.avoidClear} (and its {@code no_iris} twin) injects at
 *       {@code GL33.glClearDepth} in DH's {@code GlDhMetaRenderer_forge.setGLState}; DH 3.3 makes that call through its
 *       own {@code ILWJGLService}. The required injection fails on DH's {@code DH-PostClientInit} thread: DH never
 *       binds its renderer, every level fails to load, no LODs, and the client hung on quit.
 *       {@link ChunksFadeInDhAdjuster} points the injection at DH 3.3's call (a MixinSquared annotation adjuster).</li>
 *   <li>Its SSAO patches sample {@code TexCoord}, which DH 3.3's SSAO shaders call {@code texCoord}: they would not
 *       compile. {@code mixin.client.chunksfadein.ShaderInjectorDhSsaoMixin} renames the input in what Chunks Fade
 *       In's shader injector hands back, only where the shader declares {@code in vec2 texCoord;}.</li>
 * </ul>
 *
 * <p>Modes: {@link Mode#REPAIR} by default (Chunks Fade In's DH support works as it did on DH 3.2: LODs fade in, and
 * vanilla chunks fade in from the LODs behind them). {@code -Dcamafy.chunksFadeInDhRepair=false} gives
 * {@link Mode#STAND_DOWN} instead, 0.1.59's first answer: {@link ChunksFadeInDhCanceller} leaves Chunks Fade In's whole
 * DH package out (DH works, vanilla chunks fade in from the sky, LODs don't fade). {@code
 * -Dcamafy.chunksFadeInDhStandDown=false} turns Camafy's handling off ({@link Mode#NONE}: Chunks Fade In as shipped).
 * Only for Chunks Fade In up to 3.0.25 on the 1.20 line with DH 3.3 or later, so a Chunks Fade In that supports DH 3.3
 * lifts it on its own. Chunks Fade In is GPL-3.0 (kerudion / koteinik, github.com/kerudion/chunksfadein), as Camafy is;
 * nothing of its code is copied, the two fixes only move its injection point and one input name.</p>
 *
 * <p>Asked from FML's loading list (mixin plugins, cancellers and adjusters run before {@code ModList} exists), once.
 * To remove the whole patch: this package, {@code mixin/client/chunksfadein} with its line in camafy.mixins.json and
 * its gate in {@code CamafyMixinPlugin}, the two MixinSquared services files and the {@code MIXIN CANCELLERS} block in
 * build.gradle.</p>
 */
public final class ChunksFadeInDh {
    private ChunksFadeInDh() {
    }

    public enum Mode {
        /** Not Chunks Fade In 3.0.25 or older with DH 3.3 or newer, or switched off: Camafy does nothing. */
        NONE,
        /** Chunks Fade In's DH support is repaired for DH 3.3 (the default). */
        REPAIR,
        /** Chunks Fade In's DH support is left out ({@code -Dcamafy.chunksFadeInDhRepair=false}). */
        STAND_DOWN
    }

    /** Decided once, on whichever thread asks first. */
    private static final class Holder {
        static final Mode MODE = decide();
    }

    public static Mode mode() {
        return Holder.MODE;
    }

    private static Mode decide() {
        if (!net.camacraft.camafy.patch.Patches.isOn("chunksfadein_dh")) return Mode.NONE; // 0.1.110: as shipped unless the patch is on
        if ("false".equalsIgnoreCase(System.getProperty("camafy.chunksFadeInDhStandDown"))) return Mode.NONE;
        ArtifactVersion cfi = version("chunksfadein"), dh = version("distanthorizons");
        if (cfi == null || dh == null) return Mode.NONE;
        String qualifier = cfi.getQualifier() == null ? "" : cfi.getQualifier();
        boolean oldCfi = qualifier.startsWith("1.20") && (cfi.getMajorVersion() < 3
                || cfi.getMajorVersion() == 3 && (cfi.getMinorVersion() == 0 && cfi.getIncrementalVersion() <= 25));
        boolean newDh = dh.getMajorVersion() > 3 || dh.getMajorVersion() == 3 && dh.getMinorVersion() >= 3;
        if (!oldCfi || !newDh) return Mode.NONE;
        if ("false".equalsIgnoreCase(System.getProperty("camafy.chunksFadeInDhRepair"))) {
            LoggerFactory.getLogger("Camafy").warn("[Camafy] Chunks Fade In {} was built for Distant Horizons 3.2 and breaks DH {} at startup;"
                    + " its DH support is left out (-Dcamafy.chunksFadeInDhRepair=false): chunks still fade in, DH's LODs don't.", cfi, dh);
            return Mode.STAND_DOWN;
        }
        LoggerFactory.getLogger("Camafy").info("[Camafy] Chunks Fade In {} was built for Distant Horizons 3.2; its DH support is repaired"
                + " for DH {} (-Dcamafy.chunksFadeInDhRepair=false leaves it out instead).", cfi, dh);
        return Mode.REPAIR;
    }

    private static ArtifactVersion version(String modId) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return null;
        ModFileInfo file = mods.getModFileById(modId);
        return file == null || file.getMods().isEmpty() ? null : file.getMods().get(0).getVersion();
    }
}
