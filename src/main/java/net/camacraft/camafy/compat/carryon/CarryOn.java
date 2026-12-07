package net.camacraft.camafy.compat.carryon;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Carry On (mod id {@code carryon}, by Tschipp): whether a player is carrying a block or a mob in both arms (0.1.111).
 * A player who carries something has no free hand, whatever the hotbar slot holds (Carry On empties nothing: the
 * carried thing lives in its own synced player data). Reached by name, never compiled against: Carry On 2.1's
 * {@code tschipp.carryon.common.carry.CarryOnDataManager.getCarryData(Player).isCarrying()}, which both sides can ask
 * (the data is synced to the client). Without Carry On, or once a lookup or a call failed (a later release that
 * renamed it), nobody carries anything.
 *
 * <p>Since 0.1.143 a mod can also say what Carry On may <b>not</b> pick up: a {@link BlockRule} for a block at a
 * position (a shop's container, a protected block), an {@link EntityRule} for an entity (a shopkeeper). Camafy's hook at
 * the head of Carry On's {@code PickupHandler.tryPickUpBlock} and {@code tryPickupEntity} asks every rule; one that
 * says no ends the pickup there, before Carry On's own checks, with no message (the click goes on as if Carry On
 * weren't there: the block's own use, the other mods' handlers). Library code: nothing is asked while no rule is
 * registered. A rule that throws is dropped with one log line, so a broken rule never stops the game.
 */
public final class CarryOn {
    public static final String MOD_ID = "carryon";

    /** Whether {@code player} may pick up the block at {@code pos} with Carry On. Server thread. */
    @FunctionalInterface
    public interface BlockRule {
        boolean mayPickUp(ServerPlayer player, Level level, BlockPos pos);
    }

    /** Whether {@code player} may pick up {@code entity} with Carry On. Server thread. */
    @FunctionalInterface
    public interface EntityRule {
        boolean mayPickUp(ServerPlayer player, Entity entity);
    }

    private static final CopyOnWriteArrayList<BlockRule> BLOCK_RULES = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<EntityRule> ENTITY_RULES = new CopyOnWriteArrayList<>();

    private static volatile boolean resolved;
    private static MethodHandle getCarryData;
    private static MethodHandle isCarrying;

    private CarryOn() {}

    /** Adds a rule Carry On's block pickups must pass (0.1.143). */
    public static void refuseBlocks(BlockRule rule) {
        if (rule != null) BLOCK_RULES.addIfAbsent(rule);
    }

    /** Adds a rule Carry On's entity pickups must pass (0.1.143). */
    public static void refuseEntities(EntityRule rule) {
        if (rule != null) ENTITY_RULES.addIfAbsent(rule);
    }

    /** Whether every registered rule lets {@code player} pick up the block at {@code pos} (true with no rules). */
    public static boolean mayPickUpBlock(ServerPlayer player, Level level, BlockPos pos) {
        if (BLOCK_RULES.isEmpty() || player == null || level == null || pos == null) return true;
        for (BlockRule r : BLOCK_RULES) {
            try {
                if (!r.mayPickUp(player, level, pos)) return false;
            } catch (RuntimeException e) {
                BLOCK_RULES.remove(r);
                Camafy.LOGGER.warn("[Camafy] A Carry On block rule failed and is dropped: {}", e.toString());
            }
        }
        return true;
    }

    /** Whether every registered rule lets {@code player} pick up {@code entity} (true with no rules). */
    public static boolean mayPickUpEntity(ServerPlayer player, Entity entity) {
        if (ENTITY_RULES.isEmpty() || player == null || entity == null) return true;
        for (EntityRule r : ENTITY_RULES) {
            try {
                if (!r.mayPickUp(player, entity)) return false;
            } catch (RuntimeException e) {
                ENTITY_RULES.remove(r);
                Camafy.LOGGER.warn("[Camafy] A Carry On entity rule failed and is dropped: {}", e.toString());
            }
        }
        return true;
    }

    /** How many rules are registered (the tests). */
    public static int rules() {
        return BLOCK_RULES.size() + ENTITY_RULES.size();
    }

    /** Whether the player carries a block or a mob with Carry On (false without the mod). Either side. */
    public static boolean isCarrying(Player player) {
        if (player == null || !resolve()) return false;
        try {
            Object data = getCarryData.invoke(player);
            return data != null && (boolean) isCarrying.invoke(data);
        } catch (Throwable e) {
            getCarryData = null;
            Camafy.LOGGER.warn("[Camafy] Carry On's carry data couldn't be read; carrying players count as empty-handed: {}", e.toString());
            return false;
        }
    }

    private static boolean resolve() {
        if (resolved) return getCarryData != null;
        synchronized (CarryOn.class) {
            if (resolved) return getCarryData != null;
            try {
                if (ModPresence.isLoaded(MOD_ID)) {
                    Class<?> manager = Class.forName("tschipp.carryon.common.carry.CarryOnDataManager", true, CarryOn.class.getClassLoader());
                    Class<?> data = Class.forName("tschipp.carryon.common.carry.CarryOnData", true, CarryOn.class.getClassLoader());
                    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                    getCarryData = lookup.findStatic(manager, "getCarryData", MethodType.methodType(data, Player.class));
                    isCarrying = lookup.findVirtual(data, "isCarrying", MethodType.methodType(boolean.class));
                }
            } catch (Throwable e) {
                getCarryData = null;
                Camafy.LOGGER.warn("[Camafy] Carry On is installed but its carry data wasn't found; carrying players count as empty-handed: {}", e.toString());
            }
            resolved = true;
            return getCarryData != null;
        }
    }
}
