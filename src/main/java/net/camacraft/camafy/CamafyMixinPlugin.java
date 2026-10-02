package net.camacraft.camafy;

import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Decides which of Camafy's mixins apply. Everything applies, except fluid-logging's mixins into
 * Embeddium (only with Embeddium) and the fixes for bugs of one
 * Valkyrien Skies build, which apply only with that build (they target methods VS itself adds or
 * behaviour measured on it): without VS, or with another version, they're left out, the latter with
 * a warning.
 */
public final class CamafyMixinPlugin implements IMixinConfigPlugin {
    /** Mixins that fix Valkyrien Skies 2.4.11 and must not apply to anything else. */
    private static final Set<String> VS_2_4_11_ONLY = Set.of(
            "net.camacraft.camafy.mixin.vs.ClearedChunkHeightmapsMixin",
            "net.camacraft.camafy.mixin.vs.PhysShipForceLedgerMixin");

    /** Fluid-logging's mixins into Embeddium's chunk meshing: only with Embeddium installed. */
    private static final String EMBEDDIUM_MIXINS = "net.camacraft.camafy.mixin.client.embeddium.";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.startsWith(EMBEDDIUM_MIXINS)) return hasMod("embeddium");
        if (!VS_2_4_11_ONLY.contains(mixinClassName)) return true;
        String version = vsVersion();
        if (version == null) return false; // no Valkyrien Skies: nothing to fix
        if (!version.startsWith("2.4.11")) {
            LoggerFactory.getLogger("Camafy").warn("Camafy: Valkyrien Skies {} isn't the 2.4.11 build {} was written for;"
                    + " it is left out", version, mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
            return false;
        }
        return true;
    }

    /** Whether a mod is in FML's loading list (mixin plugins run before {@code ModList} exists). */
    private static boolean hasMod(String modId) {
        LoadingModList mods = LoadingModList.get();
        return mods != null && mods.getModFileById(modId) != null;
    }

    /** VS's version from FML's loading list (mixin plugins run before {@code ModList} exists), or null without VS. */
    private static String vsVersion() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return null;
        ModFileInfo vs = mods.getModFileById("valkyrienskies");
        if (vs == null || vs.getMods().isEmpty()) return null;
        return vs.getMods().get(0).getVersion().toString();
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
