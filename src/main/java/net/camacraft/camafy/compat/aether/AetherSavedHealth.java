package net.camacraft.camafy.compat.aether;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The Aether's saved health is never put back on a dead player (0.1.124, patch {@code aether_dead_revival}).
 *
 * <p>The Aether 1.20.1-1.5.2 gives a player extra hearts with its life shards, through a max-health modifier
 * ({@code AetherPlayerCapability.getLifeShardHealthAttributeModifier}) that is transient: the game does not save it, so
 * a player who logs in has the plain 20 for a moment and the game's load clamps their health to it. To keep the extra
 * health, the Aether saves the health a player logs out with ({@code handleLogoutSavedHealth}, {@code SavedHealth} in
 * its {@code aether:aether_player} capability) and puts it back once the modifier is on again
 * ({@code handleSavedHealth}, every tick from its {@code LivingTickEvent} listener: the modifier comes on in the
 * player's first tick after a login, the saved health goes back in the second). It never asks whether the player is
 * alive. A player who died before that tick (a fall carried across a server hop, or any other death in those first
 * ticks) or whose saved data says dead while the Aether's copy says 20 (data written while the player was being moved
 * between servers) is given that health back after the game has told the client they are
 * dead: the client stays on the death screen, now with hearts, and the server ignores its Respawn because the
 * player has health. The player is left there until they die again.
 *
 * <p>{@link #holdForDead}, asked at the head of {@code handleSavedHealth}: for a dead player
 * ({@link Player#isDeadOrDying}) the Aether's restore is skipped and its copy set to 0, as the Aether's own logout
 * sets it for a player who logs out dead; the player stays dead and the game's death screen and Respawn work as
 * without the Aether. A living player's restore is the Aether's own. A player who logs in dead by their own saved data
 * is treated the same: vanilla gives them the death screen, where they died, and only the Aether's restore would undo
 * the death. Through reflection on the Aether's public {@code getPlayer}, {@code getSavedHealth} and
 * {@code setSavedHealth}, nothing compiled against; applied only with the Aether 1.20.1-1.5.2 or later
 * ({@code CamafyMixinPlugin}); {@code -Dcamafy.aetherDeadStayDead=false} keeps the mixin out.
 */
public final class AetherSavedHealth {
    public static final String PATCH = "aether_dead_revival";
    private static final Logger LOGGER = LoggerFactory.getLogger("Camafy");
    private static final AtomicInteger HELD = new AtomicInteger();

    private static volatile Class<?> boundTo;
    private static volatile Method getPlayer;
    private static volatile Method getSavedHealth;
    private static volatile Method setSavedHealth;
    private static volatile boolean broken;

    private AetherSavedHealth() {
    }

    /**
     * Whether the Aether must not put its saved health back on its player now: the player is dead. A saved health above
     * 0 is set to 0 (the restore would only wait for a later tick) and counted.
     */
    public static boolean holdForDead(Object capability) {
        if (broken || capability == null || !Patches.isOn(PATCH)) return false;
        try {
            bind(capability.getClass());
            if (!(getPlayer.invoke(capability) instanceof Player player) || !player.isDeadOrDying()) return false;
            float saved = (Float) getSavedHealth.invoke(capability);
            if (saved > 0f) {
                setSavedHealth.invoke(capability, 0f);
                int n = HELD.incrementAndGet();
                LOGGER.info("[Camafy] the Aether's saved health ({}) is not put back on {}, who is dead (health {}): they stay dead and their "
                                + "death screen's Respawn works ({} held this run; patch {})", saved, player.getGameProfile().getName(),
                        player.getHealth(), n, PATCH);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            LOGGER.warn("[Camafy] the Aether's player capability isn't what patch {} was written for ({}); its saved health is left to the "
                    + "Aether", PATCH, e.toString());
            return false;
        }
    }

    /** How many times this run a dead player was kept from the Aether's saved health. */
    public static int held() {
        return HELD.get();
    }

    private static void bind(Class<?> type) throws NoSuchMethodException {
        if (boundTo == type) return;
        synchronized (AetherSavedHealth.class) {
            if (boundTo == type) return;
            getPlayer = type.getMethod("getPlayer");
            getSavedHealth = type.getMethod("getSavedHealth");
            setSavedHealth = type.getMethod("setSavedHealth", float.class);
            boundTo = type;
        }
    }
}
