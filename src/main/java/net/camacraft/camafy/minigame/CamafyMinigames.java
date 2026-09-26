package net.camacraft.camafy.minigame;

import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Wires up Camafy's minigame bridge. There is nothing to wire: providers register through
 * {@link Minigames} from their own mods, and hosts read it when a server starts. The bridge
 * listens to no events, so it costs nothing where no minigame or host is installed.
 */
public final class CamafyMinigames {
    private CamafyMinigames() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(FMLJavaModLoadingContext context) {
    }
}
