package net.camacraft.camafy.interact;

import net.camacraft.camafy.patch.Patches;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * A use the server refused puts the item back in the player's hand (0.1.138, patch {@code refused_use_resync}).
 *
 * <p>A client places a block, empties a bucket or throws a snowball the moment the player clicks, and takes the item
 * from its own copy of the hand; the server then decides. When a protection refuses it there (Open Parties and Claims
 * in a stranger's claim, which only judges on the server; spawn protection; any mod that cancels Forge's
 * {@code RightClickBlock}, {@code RightClickItem}, {@code EntityPlaceEvent} or {@code FillBucketEvent}), the block
 * comes back as it was, but the server's stack never changed, so its inventory sync sees no difference and sends
 * nothing: the client went on showing the hand one short, until the player clicked that slot in the inventory and the
 * click's own sync put it back.
 *
 * <p>So, while the server thread handles a player's use-on-block or use packet ({@code mixin.interact.RefusedUsePacketMixin},
 * {@link #begin} and {@link #endUseOn} / {@link #endUse}), the listeners below note whether one of those events was
 * cancelled for that player without the use being handled some other way (a cancellation result that consumes the
 * action is a mod doing the use itself), and whether the use on a block got as far as the game's use at all (vanilla
 * refuses before it when the player may not build there, is too far, or is waiting on a teleport). After such a
 * refusal the server sends that hand's slot once ({@code ClientboundContainerSetSlotPacket} for the player's inventory,
 * as vanilla's pick-block does). Nothing happens for uses that went through; the listeners compare one field when no
 * use packet is being handled.
 */
public final class RefusedUses {
    public static final String PATCH = "refused_use_resync";

    /** The player whose use packet the server thread is handling, or null (server thread only). */
    private static ServerPlayer handling;
    private static boolean reachedUse, refused;
    private static int resent;

    private RefusedUses() {}

    public static void init(IEventBus forge) {
        if (!Patches.isOn(PATCH)) return;
        forge.addListener(EventPriority.LOWEST, true, PlayerInteractEvent.RightClickBlock.class, RefusedUses::onRightClickBlock);
        forge.addListener(EventPriority.LOWEST, true, PlayerInteractEvent.RightClickItem.class, RefusedUses::onRightClickItem);
        forge.addListener(EventPriority.LOWEST, true, BlockEvent.EntityPlaceEvent.class, RefusedUses::onPlace);
        forge.addListener(EventPriority.LOWEST, true, FillBucketEvent.class, RefusedUses::onBucket);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (handling == null || e.getEntity() != handling) return;
        reachedUse = true;
        if (e.isCanceled() && !e.getCancellationResult().consumesAction()) refused = true;
    }

    private static void onRightClickItem(PlayerInteractEvent.RightClickItem e) {
        if (handling != null && e.getEntity() == handling && e.isCanceled() && !e.getCancellationResult().consumesAction()) refused = true;
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (handling != null && e.getEntity() == handling && e.isCanceled()) refused = true;
    }

    private static void onBucket(FillBucketEvent e) {
        if (handling != null && e.getEntity() == handling && e.isCanceled()) refused = true;
    }

    /** The server thread starts on a use packet of {@code player} (the mixin; the network thread's first pass is ignored). */
    public static void begin(ServerPlayer player) {
        if (!player.server.isSameThread()) return;
        handling = player;
        reachedUse = false;
        refused = false;
    }

    /** The use-on-block packet is handled: the hand's slot goes back to the client if the use was refused. */
    public static void endUseOn(ServerPlayer player, InteractionHand hand) {
        if (handling != player) return;
        boolean resend = refused || !reachedUse;
        handling = null;
        if (resend) resend(player, hand);
    }

    /** The use packet is handled: the hand's slot goes back to the client if a protection refused the use. */
    public static void endUse(ServerPlayer player, InteractionHand hand) {
        if (handling != player) return;
        boolean resend = refused;
        handling = null;
        if (resend) resend(player, hand);
    }

    private static void resend(ServerPlayer player, InteractionHand hand) {
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
        player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, slot, player.getInventory().getItem(slot)));
        resent++;
    }

    /** How many hand slots were sent back after refused uses since the server started (tests read it). */
    public static int resent() {
        return resent;
    }
}
