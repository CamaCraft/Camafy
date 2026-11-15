package net.camacraft.camafy.client.compat.goprone;

import net.camacraft.camafy.compat.goprone.ProneRules;
import net.camacraft.camafy.minigame.MechanicGates;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * The client half of {@link ProneRules}: when the server starts refusing the local player Go Prone's prone, a player who
 * lies down stands at once and Go Prone's toggle key lets go, so a later refusal's end does not lay them down again.
 * Client thread.
 *
 * @since 0.1.95
 */
public final class ProneClient {
    private static Method setToggleState;
    private static boolean toggleMissing;

    private ProneClient() {}

    public static void init() {
        MechanicGates.onClientChange(ProneClient::refusals);
    }

    private static void refusals(Set<String> refused) {
        if (!refused.contains(ProneRules.PRONE.toString())) return;
        Player player = Minecraft.getInstance().player;
        if (player != null) ProneRules.standUp(player);
        if (toggleMissing) return;
        try {
            if (setToggleState == null) setToggleState = Class.forName("alpvax.mc.goprone.forge.ClientProxy").getMethod("setToggleState", boolean.class);
            setToggleState.invoke(null, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            toggleMissing = true;   // the toggle stays as it was; a press while refused is refused anyway
        }
    }
}
