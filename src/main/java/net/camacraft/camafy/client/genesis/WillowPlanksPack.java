package net.camacraft.camafy.client.genesis;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.forgespi.locating.IModFile;
import net.minecraftforge.resource.PathPackResources;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The planks of VS Genesis' Withering Willow get a block state, a model and a texture (0.1.106; switch
 * {@code -Dcamafy.genesisWillowPlanks=false}).
 *
 * <p>Genesis 0.7.3 registers the block {@code genesis:withering_willow_planks} beside the willow's log, with no block
 * state, model, texture or item. A planks block and a log of one name are a wood type to Moonlight, so Every Compat
 * and Supplementaries make their blocks for it (tables, shutters, chests, bookshelves, ladders, windows, the sign post)
 * and build each one's texture from the wood's planks texture, {@code genesis:block/withering_willow_planks}. There is
 * no such file: every one of them was drawn with the missing texture, and so was the planks block itself.</p>
 *
 * <p>The three files are in Camafy's jar as a resource pack of their own ({@code camafy_packs/genesis_willow_planks}),
 * added to the game's packs only while Genesis is loaded and its own jar has no texture for the planks: a Genesis
 * that ships one is left alone. The texture is drawn from the colours of the willow log's cut face
 * ({@code tools/genesis_willow_planks.py}).</p>
 */
public final class WillowPlanksPack {
    private static final String PACK = "camafy_packs/genesis_willow_planks";
    private static final String GENESIS_TEXTURE = "assets/genesis/textures/block/withering_willow_planks.png";

    private WillowPlanksPack() {}

    public static void init(IEventBus modBus) {
        if (!net.camacraft.camafy.patch.Patches.isOn("genesis_willow_planks")) return;
        if ("false".equalsIgnoreCase(System.getProperty("camafy.genesisWillowPlanks"))) return;
        if (!ModList.get().isLoaded("genesis")) return;
        modBus.addListener(WillowPlanksPack::addPack);
    }

    private static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        try {
            IModFile genesis = ModList.get().getModFileById("genesis").getFile();
            if (Files.exists(genesis.findResource(GENESIS_TEXTURE))) return; // Genesis draws its own planks
            Path root = ModList.get().getModFileById(Camafy.MODID).getFile().findResource(PACK);
            if (!Files.isDirectory(root)) {
                Camafy.LOGGER.warn("Camafy's Withering Willow planks pack is missing from its jar ({})", PACK);
                return;
            }
            // hidden: always on and not listed among the packs a player sorts (as each mod's own resources are)
            Pack.Info info = new Pack.Info(Component.literal("The planks of VS Genesis' Withering Willow"), 15, 15,
                    FeatureFlagSet.of(), true);
            Pack pack = Pack.create("builtin/camafy_genesis_willow_planks", Component.literal("Camafy: Withering Willow planks"),
                    true, id -> new PathPackResources(id, true, root), info,
                    PackType.CLIENT_RESOURCES, Pack.Position.BOTTOM, false, PackSource.BUILT_IN);
            event.addRepositorySource(consumer -> consumer.accept(pack));
            Camafy.LOGGER.info("Genesis has no texture for its Withering Willow planks: Camafy's is added (-Dcamafy.genesisWillowPlanks=false leaves it out)");
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy's Withering Willow planks pack was not added", e);
        }
    }
}
