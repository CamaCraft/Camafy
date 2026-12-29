package net.camacraft.camafy.compat.vs;

import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.weight.WeightSources;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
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
        // Ship collisions: gathered at the start of each server tick (a volatile read while
        // nobody subscribes), and nothing from one server may reach the next.
        // Dimensions made or deleted while the server runs (Multiworld): VS takes them at the next tick's start.
        net.camacraft.camafy.compat.vs.impl.RuntimeDimensions.init(MinecraftForge.EVENT_BUS);
        MinecraftForge.EVENT_BUS.addListener(ShipCollisions::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(ShipCollisions::onServerAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(ShipCollisions::onServerStopped);
        // Ship joints: activations, tears and drops settled at the end of each server tick.
        MinecraftForge.EVENT_BUS.addListener(ShipJoints::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(ShipJoints::onServerStopped);
        // Scaled ships' drag and the contact governor (camafy-common.toml, valkyrienSkies.*): server-side upkeep.
        MinecraftForge.EVENT_BUS.addListener(ShipJoints::onShipSafetyTick);
        // Redstone across ship boundaries (valkyrienSkies.redstoneBridge): each level's ships followed at the end
        // of its tick, updates carried across as blocks notify their neighbours.
        MinecraftForge.EVENT_BUS.addListener(ShipRedstone::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipRedstone::onNeighborNotify);
        MinecraftForge.EVENT_BUS.addListener(ShipRedstone::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(ShipRedstone::onServerStopped);
        // Ships and fire (valkyrienSkies.shipsSmotherFire / shipsCatchFire): each level's ships looked at every few ticks,
        // the burning ones sent to the players on camafy:shipfire.
        ShipFireNet.register();
        MinecraftForge.EVENT_BUS.addListener(ShipFire::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipFire::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(ShipFire::onServerStopped);
        // A jukebox assembled into a ship while it plays resumes its disc there (valkyrienSkies.jukeboxesFollowShips).
        ShipJukebox.register();
        // Furniture put on a ship stays on it, kept in the shipyard (Vanilla Backport's cushions, #camafy:ship_furniture; patch ship_cushions).
        MinecraftForge.EVENT_BUS.addListener(ShipFurniture::onTagsUpdated);
        MinecraftForge.EVENT_BUS.addListener(ShipFurniture::onDismount);
        MinecraftForge.EVENT_BUS.addListener(ShipFurniture::onServerTick);
        // A ship let go of after being static is woken in the physics engine (valkyrienSkies.wakeUnfrozenShips).
        MinecraftForge.EVENT_BUS.addListener(ShipWake::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipWake::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(ShipWake::onServerStopped);
        // A ship that starts turning far faster than anything flown does gets a line in the log (ShipSpinWatch).
        MinecraftForge.EVENT_BUS.addListener(ShipSpinWatch::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipSpinWatch::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(ShipSpinWatch::onServerStopped);
        // Clockwork's empty balloon and wander controllers come off scaled ships (valkyrienSkies.clockworkControllersOffSmallShips).
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.ClockworkControllers::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.ClockworkControllers::onServerStopped);
        // Ships follow paths of nodes (valkyrienSkies.shipPaths; /shippath; Game Start's arena ships).
        MinecraftForge.EVENT_BUS.addListener(ShipPaths::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipPaths::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(ShipPaths::onServerStopped);
        MinecraftForge.EVENT_BUS.addListener(ShipPathCommand::onRegister);
        // A restart path's jump leaves its riders where they are: their clients are told first (camafy:shippath, 0.1.138).
        ShipPathNet.register();
        // Whoever gets out of a vehicle on a moving ship is told its place on the ship (camafy:aboard; patch vs_getting_out).
        AboardPlace.register();
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, AboardPlace::onMount);
        MinecraftForge.EVENT_BUS.addListener(AboardPlace::onServerTick);
        // Ships drift with the current of the water they float in (valkyrienSkies.shipsDriftInCurrents).
        MinecraftForge.EVENT_BUS.addListener(ShipCurrents::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(ShipCurrents::onLevelUnload);
        // Shipyard cells across a chunk border from a ship's blocks relit once its chunks are in (valkyrienSkies.shipyardBorderLight).
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.ShipyardBorderLight::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.ShipyardBorderLight::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.ShipyardBorderLight::onServerStopped);
        // Ships' coats (liquids.coatings): each level's ships sampled once a second for the liquid they sit in.
        MinecraftForge.EVENT_BUS.addListener(ShipCoats::onLevelTick);
        MinecraftForge.EVENT_BUS.addListener(net.camacraft.camafy.compat.vs.impl.RespawnedPlayers::onClone);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) ShipFire.onPlayerChangedLevel(p);
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) ShipFire.onPlayerChangedLevel(p);
        });
        // Ad Astra's gravity for ships: VS reads its dimension table while the levels are built,
        // just after ServerAboutToStart. LOWEST, so an entry any other mod adds then is kept.
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, ShipGravitySync::onServerAboutToStart);
        MinecraftForge.EVENT_BUS.addListener(ShipGravitySync::onDatapackSync);
        MinecraftForge.EVENT_BUS.addListener(ShipGravitySync::onServerStopped);
    }

    private static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            ShipForces.setup();
            // collision listeners are registered by the first subscription, from here on
            ShipCollisions.setup();
            // how VS sees moving pistons: before the first world loads, when VS builds its block table
            VsBackend b = VsSupport.ready(VsSupport.SHIP_SAFETY);
            if (b != null) {
                try {
                    b.registerBlockStateFixes();
                } catch (Throwable t) {
                    VsSupport.fail(VsSupport.SHIP_SAFETY, t);
                }
            }
        });
    }
}
