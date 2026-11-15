package net.camacraft.camafy.compat.matchswitches;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * Mechanics of other mods in the pack that a host can switch off for a player through {@link MatchPolicies#mayUse},
 * each reached by one hook of Camafy's at the server's own decision point (plain Mixin, by name, optional; in
 * {@code mixin.carryon}, {@code mixin.veinmining}, {@code mixin.multimine}, {@code mixin.waystones}):
 * <ul>
 *   <li>{@link #CARRY} {@code carryon:pickup}: Carry On picking up a block, a mob or a player
 *       ({@code PickupHandler.tryPickUpBlock} and {@code tryPickupEntity}); {@code -Dcamafy.carryOnRules=false}.</li>
 *   <li>{@link #VEIN_MINE} {@code veinmining:vein_mine}: Vein Mining breaking the blocks around one the player broke
 *       ({@code VeinMiningLogic.veinMine}); the block itself breaks as any block does. {@code -Dcamafy.veinMiningRules=false}.</li>
 *   <li>{@link #SHARED_MINING} {@code multimine:mine}: Multimine's progress on a block that several players dig or one
 *       comes back to ({@code MultiMineServer.onClientSentPartialBlockPacket}, which takes a client's block coordinates
 *       as they come); the game's own digging is untouched. {@code -Dcamafy.multimineRules=false}.</li>
 *   <li>{@link #WAYSTONE} {@code waystones:teleport}: any Waystones teleport (a waystone, a warp stone, a scroll;
 *       {@code PlayerWaystoneManager.tryTeleport}), refused with Waystones' own "cancelled" message.
 *       {@code -Dcamafy.waystonesRules=false}.</li>
 * </ul>
 * At server start each mod that is installed is checked for the method its hook needs; one that has changed gets one
 * log line and its hook never acts (it is optional). Nothing is asked while no host is registered.
 *
 * @since 0.1.95
 */
public final class MatchSwitches {
    public static final ResourceLocation CARRY = new ResourceLocation("carryon", "pickup");
    public static final ResourceLocation VEIN_MINE = new ResourceLocation("veinmining", "vein_mine");
    public static final ResourceLocation SHARED_MINING = new ResourceLocation("multimine", "mine");
    public static final ResourceLocation WAYSTONE = new ResourceLocation("waystones", "teleport");

    private MatchSwitches() {}

    /** Called once from Camafy's mod constructor. */
    public static void init(IEventBus forge) {
        forge.addListener((ServerAboutToStartEvent e) -> check());
    }

    /** Whether the player is refused the mechanic right now: false for anything that is not a player, and with no host. */
    public static boolean refused(@Nullable Entity entity, ResourceLocation mechanic) {
        return entity instanceof ServerPlayer player && MatchPolicies.any() && !MatchPolicies.mayUse(player, mechanic);
    }

    private static void check() {
        need("carryon", "camafy.carryOnRules", "Carry On", "tschipp.carryon.common.carry.PickupHandler", "tryPickupEntity", "carrying");
        need("veinmining", "camafy.veinMiningRules", "Vein Mining", "com.illusivesoulworks.veinmining.common.veinmining.logic.VeinMiningLogic", "veinMine", "vein mining");
        need("multimine", "camafy.multimineRules", "Multimine", "atomicstryker.multimine.common.MultiMineServer", "onClientSentPartialBlockPacket", "shared mining");
        need("waystones", "camafy.waystonesRules", "Waystones", "net.blay09.mods.waystones.core.PlayerWaystoneManager", "tryTeleport", "waystone teleports");
    }

    private static void need(String modId, String property, String name, String className, String method, String what) {
        if (!ModPresence.isLoaded(modId) || "false".equals(System.getProperty(property))) return;
        try {
            for (Method m : Class.forName(className).getDeclaredMethods()) if (m.getName().equals(method)) return;
            throw new NoSuchMethodException(className + "." + method);
        } catch (ReflectiveOperationException | LinkageError e) {
            Camafy.LOGGER.warn("[Camafy] {} is not the version its match switch was written for ({}): {} can't be refused by a host", name, e.toString(), what);
        }
    }
}
