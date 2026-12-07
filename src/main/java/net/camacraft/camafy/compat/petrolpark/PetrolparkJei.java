package net.camacraft.camafy.compat.petrolpark;

import net.camacraft.camafy.patch.Patches;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.fml.loading.moddiscovery.ModFileInfo;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Petrolpark's Library 1.4 hands JEI its recipe plugin ({@code com.petrolpark.compat.jei.PetrolparkJEI}: the categories of
 * Petrolpark's add-ons, Petrol's Parts in the main pack) from a mixin into JEI's client start
 * ({@code compat.jei.client.JustEnoughItemsClientMixin}, at the constructor's return), which captures the constructor's
 * local variables to reach the plugin list. JEI 15.75 added a local ahead of them (its config data, the class file
 * {@code mezz/jei/library/config/JeiConfigData}), the capture no longer matches, and the mixin is required: JEI failed to
 * construct ("Critical injection failure") and the game stopped with every mod in a broken state.
 *
 * <p>Patch {@code petrolpark_jei_plugin}: on a JEI that has that class, the mixin is left out ({@link PetrolparkJeiCanceller},
 * through MixinSquared) and Camafy adds the same plugin where JEI collects its plugins
 * ({@code mixin.client.jei.ForgePluginFinderPetrolparkMixin}, at the return of
 * {@code ForgePluginFinder.getModPlugins}), the list the constructor's local held: JEI gets Petrolpark's categories as
 * before. Only with Petrolpark's Library 1.4.x; not with {@code -Dcamafy.petrolparkJeiPlugin=false}. With JEI 15.56 and
 * other builds before the change, nothing is done.
 *
 * <p>JEI is named here only by class-file path (as {@code CamafyMixinPlugin} does), never imported: the canceller asks this
 * class while the mixin configs load, in every build, so it can't live in {@code client/compat/jei}, which a build
 * without JEI leaves out.
 *
 * @since 0.1.145
 */
public final class PetrolparkJei {
    /** Petrolpark's mixin that this repair replaces. */
    public static final String MIXIN = "com.petrolpark.mixin.compat.jei.client.JustEnoughItemsClientMixin";
    private static final String PLUGIN = "com.petrolpark.compat.jei.PetrolparkJEI";
    private static boolean added;

    private PetrolparkJei() {}

    /** Whether the repair acts in this game: decided once from the loading mods, the same answer in every class loader. */
    public static boolean repairs() {
        return Holder.ON;
    }

    private static final class Holder {
        static final boolean ON = decide();
    }

    private static boolean decide() {
        if ("false".equalsIgnoreCase(System.getProperty("camafy.petrolparkJeiPlugin"))) return false;
        String petrolpark = version("petrolpark");
        String jei = version("jei");
        if (petrolpark == null || jei == null || !petrolpark.startsWith("1.4.") || !jei.startsWith("15.")) return false;
        if (!hasClassFile("mezz/jei/library/config/JeiConfigData.class") || !hasClassFile("com/petrolpark/compat/jei/PetrolparkJEI.class")) return false;
        if (!Patches.isOn("petrolpark_jei_plugin")) {
            LoggerFactory.getLogger("Camafy").warn("[Camafy] JEI {} with Petrolpark's Library {}: Petrolpark's JEI mixin no longer fits this JEI and stops it"
                    + " from starting; patch petrolpark_jei_plugin is off, so it is left as shipped", jei, petrolpark);
            return false;
        }
        LoggerFactory.getLogger("Camafy").info("[Camafy] JEI {} with Petrolpark's Library {}: Petrolpark's JEI mixin (JustEnoughItemsClientMixin) is left out"
                + " and its JEI plugin is handed to JEI with the other plugins (patch petrolpark_jei_plugin, -Dcamafy.petrolparkJeiPlugin=false)", jei, petrolpark);
        return true;
    }

    /**
     * Adds Petrolpark's JEI plugin to the plugins JEI found, unless it is there already. Returns the list to use: the same
     * one, or a copy when JEI's can't be added to.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List<?> withPlugin(List<?> plugins) {
        if (plugins == null) return null;
        try {
            Class<?> type = Class.forName(PLUGIN);
            for (Object plugin : plugins) if (type.isInstance(plugin)) return plugins;
            Object plugin = type.getConstructor().newInstance();
            List result = plugins;
            try {
                result.add(plugin);
            } catch (UnsupportedOperationException e) {
                result = new ArrayList<>(plugins);
                result.add(plugin);
            }
            if (!added) {
                added = true;
                LoggerFactory.getLogger("Camafy").info("[Camafy] Petrolpark's JEI plugin handed to JEI ({} plugins)", result.size());
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LoggerFactory.getLogger("Camafy").warn("[Camafy] couldn't hand Petrolpark's JEI plugin to JEI: {}", e.toString());
            return plugins;
        }
    }

    private static String version(String modId) {
        LoadingModList mods = LoadingModList.get();
        if (mods == null) return null;
        ModFileInfo file = mods.getModFileById(modId);
        return file == null || file.getMods().isEmpty() ? null : file.getMods().get(0).getVersion().toString();
    }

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
}
