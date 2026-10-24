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
            "net.camacraft.camafy.mixin.vs.ShipTerrainMoveSavedMixin",
            "net.camacraft.camafy.mixin.vs.PhysShipForceLedgerMixin",
            "net.camacraft.camafy.mixin.vs.BlockStateInfoWeightlessMixin",
            "net.camacraft.camafy.mixin.vs.VsShipCheckCallbackMixin",
            "net.camacraft.camafy.mixin.vs.ServerChunkCacheShipyardMixin",
            "net.camacraft.camafy.mixin.vs.DistanceManagerTicketTrackerMixin",
            "net.camacraft.camafy.mixin.vs.DistanceManagerShipyardHaloMixin",
            "net.camacraft.camafy.mixin.vs.ChunkStatusShipyardGenMixin",
            "net.camacraft.camafy.mixin.vs.ChunkMapShipyardGenMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipCollisionUtilsHoldMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipStandMixin",
            "net.camacraft.camafy.mixin.vs.EntityShipStandWallMixin",
            "net.camacraft.camafy.mixin.vs.EntityDraggerCarryMixin",
            "net.camacraft.camafy.mixin.vs.MoveControlShipJumpMixin",
            "net.camacraft.camafy.mixin.vs.FireBlockShipSpreadMixin",
            "net.camacraft.camafy.mixin.vs.ChunkMapShipWatchersMixin",
            "net.camacraft.camafy.mixin.vs.ShipCreatePacketReplaceMixin",
            "net.camacraft.camafy.mixin.vs.ShipUnloadKeepChunksMixin",
            "net.camacraft.camafy.mixin.vs.ServerShipWorldDimensionsMixin",
            "net.camacraft.camafy.mixin.client.vs.ClientChunkCacheShipChunksMixin");

    /** Mixins that only act with Valkyrien Skies (any version): left out without it (compat.vs.ShipJukebox). */
    private static final Set<String> VS_ANY = Set.of(
            "net.camacraft.camafy.mixin.vs.JukeboxBlockEntityShipMixin");
    /** VMod 1.9's paste queue (VModUnfreezeMergeMixin, valkyrienSkies.vmodPastesAllLetGo): only with VMod 1.9.x. */
    private static final String VMOD_MIXINS = "net.camacraft.camafy.mixin.vmod.";

    /** The fix for C2ME 0.2.0-alpha.13's storage thread (compat.c2me.C2meStorageWake): only with that build of it. */
    private static final String C2ME_MIXINS = "net.camacraft.camafy.mixin.c2me.";
    /** Fluid-logging's mixins into Embeddium's chunk meshing: only with Embeddium installed. */
    private static final String EMBEDDIUM_MIXINS = "net.camacraft.camafy.mixin.client.embeddium.";
    /** Fixes to Flywheel 1.0's internals (client.render.FlywheelLightSections): only with Flywheel 1.0.x. */
    private static final String FLYWHEEL_MIXINS = "net.camacraft.camafy.mixin.client.flywheel.";
    /** Fixes to VS Genesis 0.7's clock (compat.genesis.GenesisSkyClock): only with Genesis 0.7.x (its version reads "1.20.1-0.7.x"). */
    private static final String GENESIS_MIXINS = "net.camacraft.camafy.mixin.genesis.";
    /** Genesis' planet pictures for worlds made at runtime (client.genesis.PlanetTextures): only with Genesis 0.7.x. */
    private static final String GENESIS_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.genesis.";
    /** Fantasy's world events (compat.fantasy.FantasyWorlds): only when a mod file carries Nucleoid's Fantasy (Multiworld does). */
    private static final String FANTASY_MIXINS = "net.camacraft.camafy.mixin.fantasy.";
    /** Stellar View's sky for worlds without one of their own (client.stellarview.StellarViewSkies): only with Stellar View 0.x. */
    private static final String STELLARVIEW_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.stellarview.";
    /** Thirst Was Taken's rain drinking follows the local weather (compat.thirst.Thirst.rainSip): only with the mod. */
    private static final String THIRST_MIXINS = "net.camacraft.camafy.mixin.thirst.";
    /** Create's flywheel as a real flywheel (compat.create.CreateFlywheels): only with Create 6.0.x. */
    private static final String CREATE_MIXINS = "net.camacraft.camafy.mixin.create.";
    /** Create's parts keep their angle through speed changes (client.create.SmoothKineticSpeeds): Create 6.0.x and Flywheel 1.0.x. */
    private static final String CREATE_CLIENT_MIXINS = "net.camacraft.camafy.mixin.client.create.";
    /** Clockwork 0.5's F3 debug lines leave the depth state off (a client mixin, in mixin.vs for the isolation check): only with Clockwork 0.5.x. */
    private static final String CLOCKWORK_DEBUG_DEPTH = "net.camacraft.camafy.mixin.vs.ClockworkDebugDepthMixin";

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
        if (mixinClassName.startsWith(C2ME_MIXINS)) return isC2meAlpha13();
        if (mixinClassName.startsWith(VMOD_MIXINS)) return modVersionStartsWith("the_vmod", "1.9.");
        if (VS_ANY.contains(mixinClassName)) return vsVersion() != null;
        if (mixinClassName.startsWith(EMBEDDIUM_MIXINS)) return hasMod("embeddium");
        if (mixinClassName.startsWith(FLYWHEEL_MIXINS)) return isFlywheel10();
        if (mixinClassName.startsWith(THIRST_MIXINS)) return hasMod("thirst");
        if (mixinClassName.startsWith(CREATE_MIXINS)) return modVersionStartsWith("create", "6.0.");
        if (mixinClassName.startsWith(CREATE_CLIENT_MIXINS)) return modVersionStartsWith("create", "6.0.") && hasFlywheel10();
        if (mixinClassName.startsWith(GENESIS_MIXINS)) return modVersionStartsWith("genesis", "1.20.1-0.7.");
        if (mixinClassName.startsWith(GENESIS_CLIENT_MIXINS)) return modVersionStartsWith("genesis", "1.20.1-0.7.");
        if (mixinClassName.startsWith(FANTASY_MIXINS)) return hasClassFile("xyz/nucleoid/fantasy/RuntimeWorldManager.class");
        if (mixinClassName.startsWith(STELLARVIEW_CLIENT_MIXINS)) return modVersionStartsWith("stellarview", "0.");
        if (mixinClassName.equals(CLOCKWORK_DEBUG_DEPTH)) return isClockwork05();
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

    /** Whether C2ME's chunk IO rewrite is loading in the one build its storage-thread fix was written against. */
    private static boolean isC2meAlpha13() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo c2me = mods.getModFileById("c2me_rewrites_chunkio");
        if (c2me == null || c2me.getMods().isEmpty()) return false; // no C2ME: nothing to fix
        String version = c2me.getMods().get(0).getVersion().toString();
        if (version.startsWith("0.2.0+alpha.13")) return true;
        LoggerFactory.getLogger("Camafy").warn("Camafy: C2ME {} isn't the 0.2.0+alpha.13 its storage-thread fix was written for;"
                + " it is left out", version);
        return false;
    }

    /** Whether a mod is loading in a version starting with {@code prefix} (no warning: those mixins just stand down). */
    private static boolean modVersionStartsWith(String modId, String prefix) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById(modId);
        return file != null && !file.getMods().isEmpty() && file.getMods().get(0).getVersion().toString().startsWith(prefix);
    }

    /** Whether Clockwork 0.5.x is loading (its versions read "0.5.6" or "1.20.1-0.5.8-forge-..."). */
    private static boolean isClockwork05() {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        ModFileInfo file = mods.getModFileById("vs_clockwork");
        if (file == null || file.getMods().isEmpty()) return false;
        String version = file.getMods().get(0).getVersion().toString();
        return version.startsWith("0.5.") || version.contains("-0.5.");
    }

    /** Whether any mod file carries this class (a library a mod bundles, like Multiworld's Fantasy). */
    private static boolean hasClassFile(String path) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return false;
        for (ModFileInfo file : mods.getModFiles()) {
            try {
                if (java.nio.file.Files.exists(file.getFile().findResource(path.split("/")))) return true;
            } catch (RuntimeException ignored) {
                // a file that can't be looked into carries nothing we need
            }
        }
        return false;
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
