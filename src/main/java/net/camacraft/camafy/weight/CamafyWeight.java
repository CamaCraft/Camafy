package net.camacraft.camafy.weight;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Wires up Camafy's weight system. */
public final class CamafyWeight {
    private CamafyWeight() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
        // Before Forge reads the file: a file from an older Camafy gets the retuned defaults.
        WeightConfig.migrateOldDefaults();
        context.registerConfig(ModConfig.Type.COMMON, WeightConfig.SPEC, WeightConfig.FILE_NAME); // camafy-weight.toml
        IEventBus modBus = context.getModEventBus();
        modBus.addListener(WeightConfig::onLoad);
        modBus.addListener(WeightConfig::onReload);
        // Tag entries (#minecraft:skeletons=45) are resolved once per entity type and item; a
        // /reload or joining a server can change what the tags hold.
        MinecraftForge.EVENT_BUS.addListener(WeightConfig::onTagsUpdated);
    }
}
