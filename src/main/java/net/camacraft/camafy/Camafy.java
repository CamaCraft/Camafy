package net.camacraft.camafy;

import com.mojang.logging.LogUtils;
import net.camacraft.camafy.client.CamafyClient;
import net.camacraft.camafy.compat.gravity.CamafyGravity;
import net.camacraft.camafy.compat.thirst.LiquidDrinks;
import net.camacraft.camafy.compat.vs.CamafyVs;
import net.camacraft.camafy.minigame.CamafyMinigames;
import net.camacraft.camafy.weather.CamafyWeather;
import net.camacraft.camafy.weight.CamafyWeight;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

/**
 * Camafy: the shared library behind Cama's mods. It adds no content and owns two optional network
 * channels, for weather cells and for drinking liquids by hand; it only provides the pieces each mod
 * used to carry its own copy of.
 *
 * <p>Each feature area wires itself up from its own {@code init} so the areas stay independent.
 */
@Mod(Camafy.MODID)
public final class Camafy {
    public static final String MODID = "camafy";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Camafy(FMLJavaModLoadingContext context) {
        CamafyConfig.register(context); // camafy-common.toml: Valkyrien Skies and Thirst Was Taken
        CamafyVs.init(context);
        CamafyGravity.init(context);
        CamafyWeight.init(context);
        CamafyMinigames.init(context);
        CamafyWeather.init(context);
        LiquidDrinks.init();
        net.camacraft.camafy.liquid.logging.FluidLogging.init();
        if (FMLEnvironment.dist.isClient()) CamafyClient.init(context);
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
