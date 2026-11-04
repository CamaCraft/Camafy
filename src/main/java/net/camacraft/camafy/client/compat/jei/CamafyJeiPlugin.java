package net.camacraft.camafy.client.compat.jei;

import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import net.camacraft.camafy.Camafy;
import net.minecraft.resources.ResourceLocation;

/**
 * Camafy's JEI plugin, found and made by JEI alone (never loaded without it): it hands JEI's runtime to
 * {@link JeiBans} so banned items can leave and rejoin the item list while the game runs.
 *
 * @since 0.1.70
 */
@JeiPlugin
public final class CamafyJeiPlugin implements IModPlugin {
    private static final ResourceLocation UID = Camafy.id("bans");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        JeiBans.runtimeAvailable(runtime);
    }

    @Override
    public void onRuntimeUnavailable() {
        JeiBans.runtimeUnavailable();
    }
}
