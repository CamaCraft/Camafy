package net.camacraft.camafy.compat.multiworld;

import net.camacraft.camafy.patch.Patches;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * Patch {@code multiworld_wand_staff} (0.1.139): Multiworld's portal wand is the plain wooden axe, held by anyone. Its
 * Forge handler set "position 1" on every left click of a block and "position 2" on every right click (stripping a
 * log) for every player and said so in chat each time: a player chopping with a wooden axe on a survival server got a
 * line per hit. The wand is now a wand only for whoever may make portals with it, by Multiworld's own rule for
 * {@code /mw portal}: its permission {@code multiworld.portal} or {@code multiworld.admin} (an operator of level 2, or
 * one a permissions mod grants it); for everyone else the axe is an axe and nothing is said. Hooked at the head of
 * {@code WandEventHandler.isHoldingWand} ({@code mixin.multiworld.MultiworldWandMixin}); Multiworld's permission check
 * is reached by name. {@code -Dcamafy.multiworldWandStaffOnly=false} leaves the mixin out.
 */
public final class MultiworldWand {
    public static final String PATCH = "multiworld_wand_staff";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static volatile Method has;
    private static volatile boolean noPerm;

    private MultiworldWand() {}

    /** Whether the player's wooden axe is no wand: the patch is on and the player may not make Multiworld portals. */
    public static boolean notAWand(Player player) {
        // every block click of every player passes here: the permission is asked only with a wooden axe in hand
        if (player == null || !player.getMainHandItem().is(net.minecraft.world.item.Items.WOODEN_AXE) || !Patches.isOn(PATCH)) return false;
        if (!(player instanceof ServerPlayer server)) return true;
        return !mayMakePortals(server);
    }

    /** Multiworld's own rule for {@code /mw portal}; an operator of level 2 when its check can't be reached. */
    public static boolean mayMakePortals(ServerPlayer player) {
        Method m = perm();
        if (m != null) {
            try {
                return (Boolean) m.invoke(null, player, "multiworld.portal") || (Boolean) m.invoke(null, player, "multiworld.admin");
            } catch (Throwable t) {
                noPerm = true;
                LogOnce.warn(LOGGER, "camafy-multiworld-perm", "[Camafy] Multiworld's permission check failed, the wand goes by operator level 2: {}", t.toString());
            }
        }
        return player.hasPermissions(2);
    }

    private static Method perm() {
        if (noPerm) return null;
        Method m = has;
        if (m != null) return m;
        try {
            m = Class.forName("me.isaiah.multiworld.perm.Perm").getMethod("has", ServerPlayer.class, String.class);
            has = m;
            return m;
        } catch (Throwable t) {
            noPerm = true;
            LogOnce.warn(LOGGER, "camafy-multiworld-perm", "[Camafy] Multiworld's permission check isn't there, the wand goes by operator level 2: {}", t.toString());
            return null;
        }
    }
}
