package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A grave finder only for a death that left a grave (0.1.143, patch {@code grave_finder_new_graves}). Enigmatic Graves
 * gives a respawning player a grave finder pointing at the newest grave in its death records whenever they have one at
 * all ({@code CommonEvents.spawnGraveFinder}), without asking whether the death they respawn from made a grave: with
 * {@code keepInventory} on (the mod makes no grave then), after a death whose drops another mod took or cancelled (a
 * match's own deaths, a host's "no graves" rule), or once a grave could not be placed, every respawn handed out a
 * finder to an old grave, often one emptied long ago.
 *
 * <p>Camafy notes each grave that comes into the world fresh (not loaded from disk) for its owner, forgets the note at
 * the owner's next death, and lets the mod's respawn handler give its finder only when a grave was made since that
 * death ({@code mixin.enigmaticgraves.GraveFinderRespawnMixin}, the head of the handler, by name). The note lives in
 * memory: a player who waits on the death screen across a server restart respawns without a finder (the grave is
 * still there, and {@code /restoregrave} still works). Leaving the End is not a death and stays the mod's own business.
 */
public final class GraveFinders {
    public static final String PATCH = "grave_finder_new_graves";
    /** Owner to the grave made since their last death. */
    private static final Map<UUID, UUID> MADE = new ConcurrentHashMap<>();

    private GraveFinders() {}

    public static void init(IEventBus bus) {
        if (!ModList.get().isLoaded("enigmaticgraves") || !Patches.isOn(PATCH)) return;
        bus.addListener(EventPriority.LOWEST, false, LivingDeathEvent.class, GraveFinders::onDeath);
        bus.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, GraveFinders::onJoin);
    }

    private static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof Player player && !player.level().isClientSide()) MADE.remove(player.getUUID());
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk()) return;
        Entity entity = event.getEntity();
        if (!GraveAccess.isGrave(entity)) return;
        UUID owner = GraveAccess.owner(entity);
        if (owner != null) MADE.put(owner, entity.getUUID());
    }

    /**
     * The head of Enigmatic Graves' respawn handler: true when the finder is to be held back, because the death the
     * player respawns from made no grave. Leaving the End is passed on untouched.
     */
    public static boolean withhold(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !Patches.isOn(PATCH)) return false;
        Player player = event.getEntity();
        if (player == null || player.level().isClientSide()) return false;
        return MADE.remove(player.getUUID()) == null;
    }

    /** For tests: whether a grave of this player's was made since their last death. */
    public static boolean graveSinceDeath(UUID player) {
        return MADE.containsKey(player);
    }
}
