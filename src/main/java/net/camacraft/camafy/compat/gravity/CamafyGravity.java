package net.camacraft.camafy.compat.gravity;

import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/** Wires up Camafy's gravity-provider bridge. */
public final class CamafyGravity {
    private CamafyGravity() {}

    /**
     * Called once from Camafy's mod constructor. Deliberately empty: the gravity mod pushes its
     * provider in through {@link Gravity#registerProvider} from its own constructor, and
     * {@link Gravity} works (as plain world gravity) before, after and without that, so there is
     * no ordering to set up here and no event to wait for.
     */
    public static void init(FMLJavaModLoadingContext context) {
    }
}
