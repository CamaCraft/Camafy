package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.weight.WeightSources;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Wires up Camafy's Valkyrien Skies support. Without VS it does nothing at all: no listener
 * is registered and no VS-facing class is ever loaded.
 */
public final class CamafyVs {
    private CamafyVs() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
        if (!ModPresence.isLoaded(VsSupport.MOD_ID)) return;
        // VS assigns every block a mass; the weight system uses it for block items.
        WeightSources.setBlockMassSource(Ships::blockMassKg);
        // VS's API and attachment registry are ready by common setup, and no ship can load
        // before a world does, so every ship gets the force hook from its first physics step.
        context.getModEventBus().addListener(CamafyVs::onCommonSetup);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(ShipForces::setup);
    }
}
