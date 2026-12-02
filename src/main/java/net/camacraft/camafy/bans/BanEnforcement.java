package net.camacraft.camafy.bans;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The server rules of a ban, by Forge events alone: the {@code inventory} kind (a player's inventory, ender chest, open
 * menu and carried stack swept every 20 ticks, when a menu opens, after a craft and when a ban is made; item-held
 * containers, shulker boxes and bundles, emptied of banned stacks), {@code pickup} (the pickup refused and the item
 * entity discarded; an item entity of a banned item never joins the level, so drops, loot and tosses vanish),
 * {@code use} (right and left clicks with the item, a hit on an entity with it, and a use already begun, cancelled on both sides) and
 * {@code place} (Forge's block place event cancelled, which puts the block back; a right click with a banned block item
 * is refused before vanilla predicts the placement). A player told once a minute at most, above the hotbar.
 *
 * @since 0.1.70
 */
public final class BanEnforcement {
    private static final int SWEEP_TICKS = 20;
    private static final int NOTICE_TICKS = 1200;
    private static final Map<UUID, Long> NOTICED = new HashMap<>();

    private BanEnforcement() {
    }

    static void init(IEventBus forge) {
        forge.addListener(BanEnforcement::onPlayerTick);
        forge.addListener(BanEnforcement::onContainerOpen);
        forge.addListener(BanEnforcement::onCrafted);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onPickup);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onJoin);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onRightClickItem);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onRightClickBlock);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onEntityInteract);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onEntityInteractSpecific);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onLeftClickBlock);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onAttack);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onUseStart);
        forge.addListener(EventPriority.HIGH, BanEnforcement::onPlace);
        // a placed block of an item banned with "open" (0.1.141): first of all, so nothing behind it (Carry On's pick-up
        // at HIGH, the block's own use, a menu it opens) hears the click
        forge.addListener(EventPriority.HIGHEST, BanEnforcement::onOpenBlock);
        forge.addListener(EventPriority.HIGHEST, BanEnforcement::onBreakBlock);
    }

    private static boolean active(BanKind kind) {
        return ItemBans.enabled() && ItemBans.current().has(kind);
    }

    // ---- inventories ------------------------------------------------------------------------------------------------

    private static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        if (player.tickCount % SWEEP_TICKS != 0 || !active(BanKind.INVENTORY)) return;
        sweepPlayer(player);
    }

    private static void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !active(BanKind.INVENTORY)) return;
        int n = sweepMenu(player, event.getContainer());
        if (n > 0) player.containerMenu.broadcastChanges();
    }

    private static void onCrafted(net.minecraftforge.event.entity.player.PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !active(BanKind.INVENTORY)) return;
        ItemStack made = event.getCrafting();
        if (ItemBans.isBanned(made, BanKind.INVENTORY, player)) {
            made.setCount(0);
            notice(player, made, BanKind.INVENTORY);
        }
    }

    /** Sweeps one player's inventory, ender chest, open menu and carried stack; how many stacks went. */
    public static int sweepPlayer(ServerPlayer player) {
        if (!active(BanKind.INVENTORY)) return 0;
        int n = sweepContainer(player, player.getInventory());
        n += sweepContainer(player, player.getEnderChestInventory());
        n += sweepMenu(player, player.containerMenu);
        // trinket slots and the like (inventory.ExtraSlots, 0.1.89): they were swept only while their screen was open
        n += net.camacraft.camafy.inventory.ExtraSlots.removeIf(player, stack -> {
            if (!ItemBans.isBanned(stack, BanKind.INVENTORY, player)) return false;
            notice(player, stack, BanKind.INVENTORY);
            return true;
        });
        if (n > 0) {
            player.getInventory().setChanged();
            player.containerMenu.broadcastChanges();
            player.inventoryMenu.broadcastChanges();
        }
        return n;
    }

    private static int sweepContainer(ServerPlayer player, Container container) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            if (ItemBans.isBanned(stack, BanKind.INVENTORY, player)) {
                notice(player, stack, BanKind.INVENTORY);
                container.setItem(i, ItemStack.EMPTY);
                n++;
            } else {
                n += sweepNested(player, stack);
            }
        }
        if (n > 0) container.setChanged();
        return n;
    }

    private static int sweepMenu(ServerPlayer player, AbstractContainerMenu menu) {
        if (menu == null) return 0;
        int n = 0;
        for (Slot slot : menu.slots) {
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            if (ItemBans.isBanned(stack, BanKind.INVENTORY, player)) {
                notice(player, stack, BanKind.INVENTORY);
                slot.set(ItemStack.EMPTY);
                n++;
            } else {
                n += sweepNested(player, stack);
            }
        }
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && ItemBans.isBanned(carried, BanKind.INVENTORY, player)) {
            notice(player, carried, BanKind.INVENTORY);
            menu.setCarried(ItemStack.EMPTY);
            n++;
        }
        return n;
    }

    /** Banned stacks out of an item-held container (a shulker box's {@code BlockEntityTag.Items}, a bundle's {@code Items}). */
    static int sweepNested(ServerPlayer player, ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) return 0;
        int n = 0;
        if (tag.contains("BlockEntityTag", Tag.TAG_COMPOUND)) {
            CompoundTag be = tag.getCompound("BlockEntityTag");
            if (be.contains("Items", Tag.TAG_LIST)) n += sweepItemList(player, be.getList("Items", Tag.TAG_COMPOUND));
        }
        if (tag.contains("Items", Tag.TAG_LIST)) n += sweepItemList(player, tag.getList("Items", Tag.TAG_COMPOUND));
        return n;
    }

    private static int sweepItemList(ServerPlayer player, ListTag items) {
        int n = 0;
        for (int i = items.size() - 1; i >= 0; i--) {
            ItemStack inner = ItemStack.of(items.getCompound(i));
            if (inner.isEmpty()) continue;
            if (ItemBans.isBanned(inner, BanKind.INVENTORY, player)) {
                notice(player, inner, BanKind.INVENTORY);
                items.remove(i);
                n++;
            }
        }
        return n;
    }

    /** Sweeps every online player; how many stacks went. */
    public static int sweepAll(MinecraftServer server) {
        if (!active(BanKind.INVENTORY) || server.getPlayerList() == null) return 0;
        int n = 0;
        for (ServerPlayer player : new ArrayList<>(server.getPlayerList().getPlayers())) n += sweepPlayer(player);
        return n;
    }

    // ---- the ground -------------------------------------------------------------------------------------------------

    /** Discards every item entity of a {@code pickup}-banned item in every level; how many. */
    public static int clearGround(MinecraftServer server) {
        if (!active(BanKind.PICKUP)) return 0;
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            List<ItemEntity> gone = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof ItemEntity item && ItemBans.isBanned(item.getItem(), BanKind.PICKUP, null) && !BanBypass.throwerBypasses(item)) gone.add(item);
            }
            for (ItemEntity item : gone) item.discard();
            n += gone.size();
        }
        return n;
    }

    private static void onPickup(EntityItemPickupEvent event) {
        ItemEntity item = event.getItem();
        if (item == null || !active(BanKind.PICKUP)) return;
        if (ItemBans.isBanned(item.getItem(), BanKind.PICKUP, event.getEntity())) {
            event.setCanceled(true);
            item.discard();
            notice(event.getEntity(), item.getItem(), BanKind.PICKUP);
        }
    }

    private static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof ItemEntity item) || !active(BanKind.PICKUP)) return;
        // a drop by a staff member who bypasses the bans stays (0.1.114); anyone else's, or one from a block or a mob, never joins
        if (ItemBans.isBanned(item.getItem(), BanKind.PICKUP, null) && !BanBypass.throwerBypasses(item)) event.setCanceled(true);
    }

    // ---- use and placing --------------------------------------------------------------------------------------------

    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        refuseUse(event, event.getItemStack());
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack stack = event.getItemStack();
        if (refuseUse(event, stack)) return;
        if (stack.getItem() instanceof BlockItem && active(BanKind.PLACE) && ItemBans.isBanned(stack, BanKind.PLACE, event.getEntity())) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            notice(event.getEntity(), stack, BanKind.PLACE);
        }
    }

    private static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        refuseUse(event, event.getItemStack());
    }

    private static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        refuseUse(event, event.getItemStack());
    }

    private static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        refuseUse(event, event.getItemStack());
    }

    /** A hit with an item banned from use is no hit (0.1.89): the use kind stopped clicks on blocks and left a banned weapon its attacks. */
    private static void onAttack(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        Player player = event.getEntity();
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty() || !active(BanKind.USE) || !ItemBans.isBanned(stack, BanKind.USE, player)) return;
        event.setCanceled(true);
        notice(player, stack, BanKind.USE);
    }

    private static boolean refuseUse(PlayerInteractEvent event, ItemStack stack) {
        if (!active(BanKind.USE) || !ItemBans.isBanned(stack, BanKind.USE, event.getEntity())) return false;
        if (event.isCancelable()) event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        notice(event.getEntity(), stack, BanKind.USE);
        return true;
    }

    private static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (!(event.getEntity() instanceof Player player) || !active(BanKind.USE)) return;
        if (ItemBans.isBanned(event.getItem(), BanKind.USE, player)) {
            event.setCanceled(true);
            notice(player, event.getItem(), BanKind.USE);
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!active(BanKind.PLACE)) return;
        Item item = event.getPlacedBlock().getBlock().asItem();
        if (item == Items.AIR) return;
        Player player = event.getEntity() instanceof Player p ? p : null;
        ItemStack stack = new ItemStack(item);
        if (ItemBans.isBanned(stack, BanKind.PLACE, player)) {
            event.setCanceled(true);
            if (player != null) notice(player, stack, BanKind.PLACE);
        }
    }

    // ---- placed blocks (0.1.141) --------------------------------------------------------------------------------------

    /** The item a placed block stands for, as a stack, when the open kind is on it for this player; null otherwise. */
    private static @org.jetbrains.annotations.Nullable ItemStack openBanned(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, @org.jetbrains.annotations.Nullable Player player) {
        if (!active(BanKind.OPEN) || level == null || !level.isLoaded(pos)) return null;
        Item item = level.getBlockState(pos).getBlock().asItem();
        if (item == Items.AIR) return null;
        ItemStack stack = new ItemStack(item);
        return ItemBans.isBanned(stack, BanKind.OPEN, player) ? stack : null;
    }

    /**
     * A right click on a placed block of an item banned with {@code open}: refused on both sides (the block's menu never
     * opens, nothing is used on it, Carry On doesn't pick it up). On a Valkyrien Skies ship the click comes at the
     * block's place in the shipyard, where the block is read.
     */
    private static void onOpenBlock(PlayerInteractEvent.RightClickBlock event) {
        ItemStack stack = openBanned(event.getLevel(), event.getPos(), event.getEntity());
        if (stack == null) return;
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        notice(event.getEntity(), stack, BanKind.OPEN);
    }

    /** Breaking a placed block of an item banned with {@code open}: refused (its owner's block isn't taken apart by others). */
    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.world.level.Level level)) return;
        ItemStack stack = openBanned(level, event.getPos(), event.getPlayer());
        if (stack == null) return;
        event.setCanceled(true);
        notice(event.getPlayer(), stack, BanKind.OPEN);
    }

    // ---- the notice -------------------------------------------------------------------------------------------------

    /** Tells a server player, once a minute at most, that the item is banned (and why, when the entry says). */
    static void notice(Player player, ItemStack stack, BanKind kind) {
        if (!(player instanceof ServerPlayer sp) || !BansConfig.inventoryNotice()) return;
        long now = sp.level().getGameTime();
        Long last = NOTICED.get(sp.getUUID());
        if (last != null && now - last < NOTICE_TICKS && now >= last) return;
        NOTICED.put(sp.getUUID(), now);
        BanEntry entry = ItemBans.entryFor(stack, kind);
        Component name = stack.getHoverName();
        Component text = entry != null && entry.reason != null
                ? ItemBanCommand.message("noticeReason", name, entry.reason)
                : ItemBanCommand.message("notice", name);
        sp.displayClientMessage(text, true);
    }

    /** For tests: forgets who was told when. */
    static void resetNotices() {
        NOTICED.clear();
    }
}
