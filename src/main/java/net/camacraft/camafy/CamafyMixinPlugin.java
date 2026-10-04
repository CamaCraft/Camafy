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
            "net.camacraft.camafy.mixin.vs.PhysShipForceLedgerMixin",
            "net.camacraft.camafy.mixin.vs.BlockStateInfoWeightlessMixin",
            "net.camacraft.camafy.mixin.vs.VsShipCheckCallbackMixin",
            "net.camacraft.camafy.mixin.vs.ServerChunkCacheShipyardMixin",
            "net.camacraft.camafy.mixin.client.vs.ClientChunkCacheShipChunksMixin");

    /** Fluid-logging's mixins into Embeddium's chunk meshing: only with Embeddium installed. */
    private static final String EMBEDDIUM_MIXINS = "net.camacraft.camafy.mixin.client.embeddium.";
    /** Fixes to Flywheel 1.0's internals (client.render.FlywheelLightSections): only with Flywheel 1.0.x. */
    private static final String FLYWHEEL_MIXINS = "net.camacraft.camafy.mixin.client.flywheel.";

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    /** The instanced-ships module's mixins (client.vs.instancing): VS 2.4.11, Flywheel 1.0.x and Embeddium together. */
    private static final Set<String> INSTANCED_SHIPS = Set.of(
            "net.camacraft.camafy.mixin.client.vs.ClientLevelInstancedShipsMixin",
            "net.camacraft.camafy.mixin.vs.SodiumCompatInstancedShipsMixin");

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (INSTANCED_SHIPS.contains(mixinClassName)) {
            String vs = vsVersion();
            return vs != null && vs.startsWith("2.4.11") && hasMod("embeddium") && hasFlywheel10();
        }
        if (mixinClassName.startsWith(EMBEDDIUM_MIXINS)) return hasMod("embeddium");
        if (mixinClassName.startsWith(FLYWHEEL_MIXINS)) return isFlywheel10();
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

    /**
     * Whether Flywheel 1.0.x is loading (the version its fixes were written against, the one Camafy bundles): its
     * internals change between minor versions, so any other one is left alone.
     */
    private static boolean isFlywheel10() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo flywheel = mods.getModFileById("flywheel");
        if (flywheel == null || flywheel.getMods().isEmpty()) return false;
        String version = flywheel.getMods().get(0).getVersion().toString();
        if (version.startsWith("1.0.")) return true;
        LoggerFactory.getLogger("Camafy").warn("Camafy: Flywheel {} isn't the 1.0 its light-section fix was written for; it is left out", version);
        return false;
    }

    /** Whether Flywheel 1.0.x is loading (no warning: for mixins that simply stand down without it). */
    private static boolean hasFlywheel10() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo flywheel = mods.getModFileById("flywheel");
        return flywheel != null && !flywheel.getMods().isEmpty() && flywheel.getMods().get(0).getVersion().toString().startsWith("1.0.");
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
