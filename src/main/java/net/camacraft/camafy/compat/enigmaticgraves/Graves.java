package net.camacraft.camafy.compat.enigmaticgraves;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.minigame.MatchPolicies;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Camafy's rules for Enigmatic Graves (0.1.107; {@code [graves]} in camafy-common.toml, {@code -Dcamafy.graveRules=false}
 * stands all of it down). Nothing here runs without Enigmatic Graves 1.8, and nothing changes outside these three:
 * <ul>
 * <li><b>A host decides whether a death in its match leaves a grave</b> ({@code graves.hostsDecide}): when the dying
 *     player's death drops are made, Camafy asks {@link MatchPolicies#mayUse} for the mechanic {@link #MECHANIC}; a
 *     host that says no (Game Start's rule {@code graves} off) gets no grave, and the items drop as vanilla drops them.
 *     The question is asked before Enigmatic Graves takes the drops (it listens last). Also there: a grave the mod had
 *     prepared for an earlier death whose drops never came (another mod cancelled them) is not given to the next player
 *     who dies, whoever's inventory it was made from;</li>
 * <li><b>Graves in CamaCraft Frontiers' Warzone can be robbed</b> after a day ({@link GraveRobbing});</li>
 * <li><b>{@link #bury}</b>: a minigame that keeps its deaths to itself (Game Start cancels a participant's death in an
 *     arena) puts what the player dropped into a grave of the mod's own kind, marked with the host's name.</li>
 * </ul>
 * Each grave Camafy sees gets a record in its entity data ({@code CamafyGrave}: {@code Made}, the death's real time in
 * epoch milliseconds; {@code RobbedBy}, {@code RobbedAt}; {@code Marker}, a host's mark).
 */
public final class Graves {
    /** The mechanic a host is asked about through {@link MatchPolicies#mayUse}: may this death leave a grave. */
    public static final ResourceLocation MECHANIC = new ResourceLocation("enigmaticgraves", "grave");
    private static final String KEY = "CamafyGrave";

    private Graves() {}

    /** Registers the listeners when Enigmatic Graves is loaded and the rules aren't switched off. */
    public static void init(IEventBus bus) {
        if (!GraveConfig.enabled() || !ModList.get().isLoaded("enigmaticgraves")) return;
        bus.addListener(EventPriority.LOW, false, LivingDropsEvent.class, Graves::onDrops);
        bus.addListener(EventPriority.NORMAL, false, EntityJoinLevelEvent.class, Graves::onJoin);
        bus.addListener(EventPriority.LOW, false, PlayerInteractEvent.EntityInteract.class, GraveRobbing::onInteract);
    }

    /** Whether graves can be made and read here: Enigmatic Graves 1.8 is loaded and the rules are on. */
    public static boolean available() {
        return GraveConfig.enabled() && GraveAccess.ready();
    }

    /** Whether this entity is one of Enigmatic Graves' graves. */
    public static boolean isGrave(@Nullable Entity entity) {
        return GraveConfig.enabled() && GraveAccess.isGrave(entity);
    }

    /** The grave's owner, or null for anything else. */
    @Nullable
    public static UUID ownerOf(Entity grave) {
        return isGrave(grave) ? GraveAccess.owner(grave) : null;
    }

    /** The real time of the death that made the grave (epoch milliseconds; the first time Camafy saw it, for an older one). */
    public static long madeAt(Entity grave) {
        CompoundTag mark = mark(grave);
        if (!mark.contains("Made")) mark.putLong("Made", System.currentTimeMillis());
        return mark.getLong("Made");
    }

    /** Whether someone has robbed the grave. */
    public static boolean robbed(Entity grave) {
        return isGrave(grave) && mark(grave).hasUUID("RobbedBy");
    }

    /** The mark a host gave a grave it made with {@link #bury} ("" for none). */
    public static String marker(Entity grave) {
        return isGrave(grave) ? mark(grave).getString("Marker") : "";
    }

    /**
     * Puts these items into a new grave of the owner's at their place (where Enigmatic Graves would put one) and returns
     * it, or null when there are no graves here (then the caller drops the items). For a host whose deaths are its own:
     * the items must already be out of the player's hands as far as the host is concerned (the caller clears them after).
     * The grave is the mod's own: only its owner opens it, with everything in the inventory slots the items had.
     * It gets no death record (so no grave finder and no {@code /restoregrave}) and carries {@code marker}, so the host
     * can find and {@link #discard} its graves when its match ends.
     */
    @Nullable
    public static Entity bury(ServerPlayer owner, List<ItemStack> items, String marker) {
        if (!available() || items.isEmpty()) return null;
        ServerLevel level = owner.serverLevel();
        try {
            List<ItemEntity> drops = new ArrayList<>();
            for (ItemStack stack : items) {
                if (!stack.isEmpty()) drops.add(new ItemEntity(level, owner.getX(), owner.getY(), owner.getZ(), stack.copy()));
            }
            if (drops.isEmpty()) return null;
            Entity grave = GraveAccess.newGrave(owner, drops);
            if (grave == null) return null;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            boolean needsFloor = GraveAccess.spawnPosition(level, owner.position(), at);
            // no floor block in a host's arena: a grave there stands where its owner fell
            if (needsFloor) at.set(owner.blockPosition());
            grave.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, owner.getYRot(), 0F);
            CompoundTag mark = mark(grave);
            mark.putLong("Made", System.currentTimeMillis());
            mark.putString("Marker", marker == null ? "" : marker);
            if (!level.addFreshEntity(grave)) return null;
            return grave;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Camafy.LOGGER.warn("[Camafy] a grave for {} could not be made: {}", owner.getGameProfile().getName(), e.toString());
            return null;
        }
    }

    /** Removes a grave without handing anything back (a host's grave whose match is over). */
    public static void discard(Entity grave) {
        if (!isGrave(grave)) return;
        GraveAccess.markRestored(grave);
        grave.discard();
    }

    static CompoundTag mark(Entity grave) {
        CompoundTag data = grave.getPersistentData();
        if (!data.contains(KEY, net.minecraft.nbt.Tag.TAG_COMPOUND)) data.put(KEY, new CompoundTag());
        return data.getCompound(KEY);
    }

    /** A grave's first sight on the server: its age from the mod's death record, else from now. */
    private static void onJoin(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        if (event.getLevel().isClientSide() || !GraveAccess.isGrave(entity)) return;
        CompoundTag mark = mark(entity);
        if (mark.contains("Made")) return;
        long made = 0L;
        UUID owner = GraveAccess.owner(entity);
        if (owner != null) {
            Object record = GraveAccess.record(event.getLevel(), owner, entity.getUUID());
            if (record != null) made = GraveAccess.recordTime(record);
        }
        mark.putLong("Made", made > 0L ? made : System.currentTimeMillis());
    }

    /**
     * Before Enigmatic Graves takes a dead player's drops (it listens at the lowest priority): a host's no means no grave,
     * and a grave prepared from another player's inventory is never this player's.
     */
    private static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide() || !GraveAccess.ready()) return;
        Object pending = GraveAccess.pending();
        if (pending == null) return;
        Player from = GraveAccess.pendingPlayer(pending);
        if (from != null && from != player) {
            GraveAccess.clearPending();
            Camafy.LOGGER.info("[Camafy] a grave prepared for {} was not given to {}", from.getGameProfile().getName(), player.getGameProfile().getName());
            return;
        }
        if (GraveConfig.hostsDecide() && player instanceof ServerPlayer sp && !MatchPolicies.mayUse(sp, MECHANIC)) {
            GraveAccess.clearPending();
            Camafy.LOGGER.debug("[Camafy] no grave for {}: the match's rules drop the items", sp.getGameProfile().getName());
        }
    }
}
