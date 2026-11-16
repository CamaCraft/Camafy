package net.camacraft.camafy.compat.carryon;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.world.entity.player.Player;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Carry On (mod id {@code carryon}, by Tschipp): whether a player is carrying a block or a mob in both arms (0.1.111).
 * A player who carries something has no free hand, whatever the hotbar slot holds (Carry On empties nothing: the
 * carried thing lives in its own synced player data). Reached by name, never compiled against: Carry On 2.1's
 * {@code tschipp.carryon.common.carry.CarryOnDataManager.getCarryData(Player).isCarrying()}, which both sides can ask
 * (the data is synced to the client). Without Carry On, or once a lookup or a call failed (a later release that
 * renamed it), nobody carries anything.
 */
public final class CarryOn {
    public static final String MOD_ID = "carryon";

    private static volatile boolean resolved;
    private static MethodHandle getCarryData;
    private static MethodHandle isCarrying;

    private CarryOn() {}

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
